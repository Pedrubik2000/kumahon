package eu.kanade.tachiyomi.ui.reader.viewer

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chimahon.DictionaryRepository
import chimahon.LookupResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

internal interface LookupSource {
    fun lookup(query: String): DictionaryRepository.LookupResult2
    fun loadMedia(query: String, results: List<LookupResult>): Map<String, String>
    suspend fun checkExisting(expressions: List<String>): Set<String>
}

internal class LookupEnv(
    val source: LookupSource,
    val ankiEnabled: Boolean,
    val order: (List<LookupResult>) -> List<LookupResult>,
    val onTermMatched: ((Int, Int) -> Unit)?,
    val onStart: () -> Unit,
)

internal class LookupSession(
    private val scope: CoroutineScope,
    initialLoading: Boolean,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val main: CoroutineDispatcher = Dispatchers.Main,
    private val compute: CoroutineDispatcher = Dispatchers.Default,
) {
    var stack by mutableStateOf(LookupStack())
    var isLoading by mutableStateOf(initialLoading)
    var errorMessage by mutableStateOf<String?>(null)
    var lookupGeneration by mutableIntStateOf(0)
    var lastRenderedLookupGeneration by mutableIntStateOf(-1)

    fun reset() {
        stack = LookupStack()
        isLoading = false
    }

    fun clear() {
        lookupGeneration++
        reset()
        lastRenderedLookupGeneration = -1
    }

    fun select(index: Int) {
        stack = stack.select(index)
        errorMessage = null
    }

    fun back() {
        stack = stack.back()
        errorMessage = null
    }

    fun patch(id: String, change: (LookupFrame) -> LookupFrame) {
        stack = stack.patch(id, change)
    }

    fun push(
        query: String,
        env: LookupEnv,
        isRecursive: Boolean = false,
        sentenceContext: String,
        sentenceOffsetContext: Int,
        deferredResult: Deferred<DictionaryRepository.LookupResult2>? = null,
        entryJsons: List<String>? = null,
    ) {
        if (entryJsons != null) {
            stack = stack.push(
                LookupFrame(
                    query = query,
                    sentence = sentenceContext,
                    sentenceOffset = sentenceOffsetContext,
                    results = emptyList(),
                    styles = emptyList(),
                    mediaDataUris = emptyMap(),
                    existingExpressions = emptySet(),
                    entryJsons = entryJsons,
                ),
            )
            errorMessage = null
            isLoading = false
            return
        }

        val cleanQuery = if (isRecursive) LookupStack.cleanQuery(query) else query.trim()

        if (isRecursive) {
            if (cleanQuery.isBlank()) return
            if (cleanQuery.all { it.code <= 127 }) return
        }

        val finalQuery = if (isRecursive) cleanQuery else query
        val generation = ++lookupGeneration
        env.onStart()
        val shouldShowLoading = !isRecursive && lastRenderedLookupGeneration < 0

        fun handleResult(result: DictionaryRepository.LookupResult2, orderedResults: List<LookupResult>, phaseStart: Long) {
            if (generation != lookupGeneration) return
            if (isRecursive && result.results.isEmpty()) {
                if (shouldShowLoading) isLoading = false
                return
            }

            val frame = LookupFrame(
                id = UUID.randomUUID().toString(),
                query = finalQuery,
                sentence = sentenceContext,
                sentenceOffset = sentenceOffsetContext,
                results = orderedResults,
                styles = result.styles,
                mediaDataUris = result.mediaDataUris,
                existingExpressions = emptySet(),
            )

            stack = stack.push(frame)
            errorMessage = result.error

            isLoading = false

            if (!isRecursive && orderedResults.isNotEmpty()) {
                val firstMatched = orderedResults.firstOrNull()?.matched
                if (firstMatched != null) {
                    val charCount = firstMatched.codePointCount(0, firstMatched.length)
                    val matchOffset = finalQuery.indexOf(firstMatched).coerceAtLeast(0)
                    scope.launch(main) {
                        env.onTermMatched?.invoke(charCount, matchOffset)
                    }
                }
            }

            if (env.ankiEnabled && orderedResults.isNotEmpty()) {
                val uniqueExpressions = orderedResults.map { it.term.expression }.distinct()
                scope.launch(io) {
                    val existing = env.source.checkExisting(uniqueExpressions)
                    withContext(main) {
                        patch(frame.id) { it.copy(existingExpressions = existing) }
                        Log.i(
                            "DictionaryPopup",
                            "anki_check_ms=${android.os.SystemClock.elapsedRealtime() - phaseStart} expressions=${uniqueExpressions.size}",
                        )
                    }
                }
            }

            scope.launch(io) {
                val media = env.source.loadMedia(finalQuery, orderedResults)
                if (media.isNotEmpty()) {
                    withContext(main) {
                        patch(frame.id) { it.copy(mediaDataUris = media) }
                    }
                }
            }
        }

        val deferred = deferredResult ?: if (isRecursive) {
            val result = runCatching { env.source.lookup(finalQuery) }.getOrElse {
                DictionaryRepository.LookupResult2(
                    results = emptyList(),
                    styles = emptyList(),
                    mediaDataUris = emptyMap(),
                    error = it.message,
                )
            }
            val orderedResults = env.order(result.results)
            handleResult(result, orderedResults, android.os.SystemClock.elapsedRealtime())
            return
        } else {
            scope.async(io) {
                val t0 = android.os.SystemClock.elapsedRealtime()
                env.source.lookup(finalQuery)
                    .also { Log.i("KumahonTiming", "lookup timing ${android.os.SystemClock.elapsedRealtime() - t0} ms") }
            }
        }

        if (!deferred.isCompleted) {
            scope.launch {
                if (shouldShowLoading) {
                    isLoading = true
                }
                errorMessage = null
                val phaseStart = android.os.SystemClock.elapsedRealtime()
                try {
                    val result = deferred.await()
                    val orderedResults = withContext(compute) { env.order(result.results) }
                    handleResult(result, orderedResults, phaseStart)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    if (generation != lookupGeneration) return@launch
                    errorMessage = e.message ?: "Lookup failed"
                    isLoading = false
                }
            }
        } else {
            errorMessage = null
            val phaseStart = android.os.SystemClock.elapsedRealtime()
            try {
                @OptIn(ExperimentalCoroutinesApi::class)
                val result = deferred.getCompleted()
                val orderedResults = env.order(result.results)
                handleResult(result, orderedResults, phaseStart)
            } catch (e: Exception) {
                if (generation != lookupGeneration) return
                errorMessage = e.message ?: "Lookup failed"
                isLoading = false
            }
        }
    }
}
