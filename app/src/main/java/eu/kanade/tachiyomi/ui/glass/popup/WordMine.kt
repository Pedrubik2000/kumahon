package eu.kanade.tachiyomi.ui.glass.popup

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import chimahon.srs.Cards
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kumahub.srs.Srs
import java.util.concurrent.ConcurrentHashMap

/**
 * Word card A: what the card's Add button shows per word (by [key], in memory only). PENDING and DONE read "Added · Undo" (the write runs
 * behind, one at a time in [queue]; Undo only while the write is not done or when it made a new own card, [canUndo]); FAILED reads
 * "Not added · Retry" and stays until retried or the app restarts.
 */
internal object WordMine {
    enum class S { PENDING, DONE, FAILED }

    fun key(expression: String, reading: String) = expression + "\t" + reading

    val state = mutableStateMapOf<String, S>()

    /** Mines run one at a time, in tap order. */
    val queue = Mutex()

    class Entry(val revert: () -> Unit) {
        @Volatile var job: Job? = null
        @Volatile var started = false
        /** The job's block was entered: a job that ends without it was dropped before it began. */
        @Volatile var ran = false
        @Volatile var cancelled = false
        /** The new own card this mine made (only then Undo can delete it). */
        @Volatile var cardId: Long? = null
        val finished = CompletableDeferred<Unit>()

        /** The write is about to begin; false = Undo came first, write nothing. */
        @Synchronized fun start(): Boolean { if (cancelled) return false; started = true; return true }
        @Synchronized fun cancel(): Boolean { if (started) return false; cancelled = true; return true }
    }
    private val entries = ConcurrentHashMap<String, Entry>()

    /** The tap: the button turns at once. [revert] puts the popup's "mined" mark back (Undo, failure). */
    fun begin(key: String, revert: () -> Unit): Entry = Entry(revert).also { entries[key] = it; state[key] = S.PENDING }

    /** The queued job: when it ends without ever starting (cancelled with its scope), the press is taken back. */
    fun attach(key: String, e: Entry, job: Job) {
        e.job = job
        // players end their jobs off the main thread; the state and the page's colours are Main's
        job.invokeOnCompletion {
            if (!e.ran) android.os.Handler(android.os.Looper.getMainLooper()).post { drop(key, e); if (!e.cancelled) { e.revert(); chimahon.ocr.KumapieColours.clear() } }
        }
    }

    /** A press that was never queued, or whose job ended unstarted. */
    fun drop(key: String, e: Entry) { if (entries.remove(key, e)) state.remove(key); e.finished.complete(Unit) }

    fun finish(key: String, e: Entry, ok: Boolean, cardId: Long? = null) {
        e.cardId = cardId
        if (!e.cancelled && entries[key] === e) state[key] = if (ok) S.DONE else S.FAILED
        e.finished.complete(Unit)
    }

    fun canUndo(key: String): Boolean = state[key] == S.PENDING || entries[key]?.cardId != null

    /**
     * Undo before the write started: the write never runs. After it: the NEW card this mine made is deleted (by its id); a mine that made
     * no new own card (Anki note, a card that was there) has nothing to undo. True = a card was removed, false = it could not be, null = nothing to say.
     */
    suspend fun undo(context: Context, key: String): Boolean? {
        val e = entries[key] ?: return null
        if (e.cancel()) {
            e.job?.cancel()
            state.remove(key)
            e.revert()
            chimahon.ocr.KumapieColours.clear()
            return null // nothing was written, nothing to say
        }
        e.finished.await()
        if (state[key] == S.FAILED) return null // the write failed: the button already says Not added · Retry
        val id = e.cardId ?: return false
        val removed: Boolean? = withContext(Dispatchers.IO) {
            runCatching {
                val store = Cards.store(context)
                val c = store.card(id)
                when {
                    c == null -> false
                    Srs.DELETED in c.tags.split(' ') -> null // already removed: no second tag, no second toast
                    else -> { store.updateCard(c.id, c.word, c.sentence, c.meaning, c.fields, c.tags + " " + Srs.DELETED); chimahon.srs.SyncTrigger.request(context, "undo add"); true }
                }
            }.onFailure { android.util.Log.w("WordMine", "undo failed: $it") }.getOrDefault(false)
        }
        if (removed != false) { state.remove(key); entries.remove(key, e); e.revert(); chimahon.ocr.KumapieColours.clear() }
        return removed
    }
}
