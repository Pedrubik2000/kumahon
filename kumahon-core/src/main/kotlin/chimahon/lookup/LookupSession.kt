package chimahon.lookup

import chimahon.LookupResult
import chimahon.LookupResult2
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

interface LookupSource {
    fun lookup(query: String): LookupResult2
    fun loadMedia(query: String, results: List<LookupResult>): Map<String, String>
    suspend fun checkExisting(expressions: List<String>): Set<String>
}

class LookupEnv(
    val source: LookupSource,
    val ankiEnabled: Boolean,
    val order: (List<LookupResult>) -> List<LookupResult>,
    val onTermMatched: ((Int, Int) -> Unit)?,
    val onStart: () -> Unit,
)

data class LookupState(
    val stack: LookupStack = LookupStack(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val lookupGeneration: Int = 0,
    val lastRenderedLookupGeneration: Int = -1,
)

class LookupSession(
    private val scope: CoroutineScope,
    initialLoading: Boolean,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val main: CoroutineDispatcher = Dispatchers.Main,
    private val compute: CoroutineDispatcher = Dispatchers.Default,
    private val log: (tag: String, message: String) -> Unit = { _, _ -> },
) {
    private val mutable = MutableStateFlow(LookupState(isLoading = initialLoading))
    val state: StateFlow<LookupState> = mutable

    var stack: LookupStack
        get() = mutable.value.stack
        set(v) = mutable.update { it.copy(stack = v) }
    var isLoading: Boolean
        get() = mutable.value.isLoading
        set(v) = mutable.update { it.copy(isLoading = v) }
    var errorMessage: String?
        get() = mutable.value.errorMessage
        set(v) = mutable.update { it.copy(errorMessage = v) }
    var lookupGeneration: Int
        get() = mutable.value.lookupGeneration
        set(v) = mutable.update { it.copy(lookupGeneration = v) }
    var lastRenderedLookupGeneration: Int
        get() = mutable.value.lastRenderedLookupGeneration
        set(v) = mutable.update { it.copy(lastRenderedLookupGeneration = v) }

    private fun now() = System.nanoTime() / 1_000_000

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
        deferredResult: Deferred<LookupResult2>? = null,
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

        fun handleResult(result: LookupResult2, orderedResults: List<LookupResult>, phaseStart: Long) {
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
                        log(
                            "DictionaryPopup",
                            "anki_check_ms=${now() - phaseStart} expressions=${uniqueExpressions.size}",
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
                LookupResult2(
                    results = emptyList(),
                    styles = emptyList(),
                    mediaDataUris = emptyMap(),
                    error = it.message,
                )
            }
            val orderedResults = env.order(result.results)
            handleResult(result, orderedResults, now())
            return
        } else {
            scope.async(io) {
                val t0 = now()
                env.source.lookup(finalQuery)
                    .also { log("KumahonTiming", "lookup timing ${now() - t0} ms") }
            }
        }

        if (!deferred.isCompleted) {
            scope.launch {
                if (shouldShowLoading) {
                    isLoading = true
                }
                errorMessage = null
                val phaseStart = now()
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
            val phaseStart = now()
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
