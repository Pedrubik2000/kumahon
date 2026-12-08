package eu.kanade.tachiyomi.ui.reader.viewer

import android.os.SystemClock
import android.util.Log
import chimahon.DictionaryPaths
import chimahon.DictionaryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * A tap's lookup costs 57-129 ms the first time a string is looked up (cold pages of the mapped dictionary files:
 * the hash entry, the entry and its glossary are each a random read) and 2 ms again. So when a page's OCR boxes
 * arrive, every tappable offset is looked up once in the background (results thrown away): the tap then finds warm pages.
 * One thread, and each lookup waits while a real tap's lookup is running or waiting (DictionaryRepository.prefetch).
 */
internal object OcrLookupPrefetch {
    /** What the reader looks up with (set by ReaderActivity): the repository, the paths of the lookups and the language. */
    @Volatile
    var target: Triple<DictionaryRepository, DictionaryPaths, String>? = null

    /** The reader is in the background (ReaderActivity onPause/onResume): running warm-ups stop, none start. */
    @Volatile
    var paused = false

    // ponytail: no result cache (a result is up to ~1 MB of glossaries x hundreds of offsets); add one if warm pages alone are not enough
    private const val MAX_PER_PAGE = 250

    // strings already warmed: a redraw of the same spread (preload, sharper page) must not look them all up again
    // ponytail: assumes the OS keeps their file pages; a tap after a long time may be cold again (57-129 ms)
    private val warmed = object : LinkedHashMap<String, Unit>(4096, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?) = size > 3000
    }

    /** [queries] minus the ones already warmed. */
    fun notWarmed(queries: List<String>): List<String> = synchronized(warmed) { queries.filter { it !in warmed } }

    fun markWarmed(queries: List<String>) = synchronized(warmed) { queries.forEach { warmed[it] = Unit } }

    // its own low-priority thread: a page is ~250 lookups of 5-60 ms and must not slow the page turns
    private val scope = CoroutineScope(
        SupervisorJob() + java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "lookup-prefetch").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }
        }.asCoroutineDispatcher(),
    )

    /** The queries a tap on [blocks] would send (same text as ReaderPageImageView's tap), first of each kind only. */
    fun queries(blocks: List<OcrTextBlock>): List<String> = blocks.flatMap { block ->
        block.fullText.indices
            .filter { isLookupStartChar(block.fullText[it]) }
            .map { extractOcrLookupString(block.fullText, it).trim() }
    }.filter { it.isNotBlank() }.distinct().take(MAX_PER_PAGE)

    private var shown = java.lang.ref.WeakReference<android.view.View>(null)
    private var job: Job? = null

    fun show(page: android.view.View, blocks: List<OcrTextBlock>) {
        shown = java.lang.ref.WeakReference(page)
        job?.cancel()
        job = start(blocks)
    }

    fun update(page: android.view.View, blocks: List<OcrTextBlock>) {
        val current = shown.get()
        if (current === page || current?.isAttachedToWindow != true) show(page, blocks)
    }

    private fun start(blocks: List<OcrTextBlock>): Job? {
        if (paused) return null
        val (repository, paths, language) = target ?: return null
        val queries = notWarmed(queries(blocks)).ifEmpty { return null }
        return scope.launch {
            val t0 = SystemClock.elapsedRealtime()
            val done = repository.prefetch(queries, paths, language) { !isActive || paused }
            markWarmed(queries.take(done))
            Log.i("KumahonTiming", "lookup prefetch: $done of ${queries.size} offsets in ${SystemClock.elapsedRealtime() - t0} ms")
        }
    }
}
