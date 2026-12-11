package eu.kanade.tachiyomi.ui.reader.viewer

import chimahon.mine.MineResult
import eu.kanade.tachiyomi.ui.glass.popup.WordMine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal interface MineHost {
    fun setExisting(expression: String, add: Boolean)
    fun paint()
    fun clearColours()
    fun isCurrent(): Boolean
    fun dismiss()
    fun cropTriggered(noteId: Long)
    fun warnings(list: List<chimahon.anki.AnkiMediaWarning>)
    fun toastAdded()
    fun toastExists()
    fun openCard(noteId: Long)
    fun failed(result: MineResult)
}

internal class WordMiner(
    private val scope: CoroutineScope,
    private val main: CoroutineDispatcher,
    private val launcher: ((suspend () -> Unit, (Job) -> Unit) -> Boolean)?,
    private val busy: Boolean,
    private val onBusy: () -> Unit,
    private val host: MineHost,
) {
    private fun submit(onJob: (Job) -> Unit, block: suspend () -> Unit): Boolean {
        if (launcher == null) {
            onJob(scope.launch { WordMine.queue.withLock { block() } })
            return true
        }
        if (busy || !launcher.invoke(block, onJob)) {
            onBusy()
            return false
        }
        return true
    }

    private suspend fun handle(result: MineResult, expr: String, crop: Boolean) {
        when (result) {
            is MineResult.Added -> {
                host.warnings(result.warnings)
                host.setExisting(expr, true)
                if (crop) {
                    if (host.isCurrent()) host.dismiss()
                    if (!result.own) host.cropTriggered(result.id)
                } else if (!result.own) {
                    host.toastAdded()
                }
            }
            is MineResult.Duplicate -> {
                host.setExisting(expr, true)
                host.toastExists()
            }
            is MineResult.Open -> {
                host.setExisting(expr, true)
                host.openCard(result.id)
            }
            else -> host.failed(result)
        }
    }

    fun mine(
        expr: String,
        reading: String,
        optimistic: Boolean,
        forceOpen: Boolean,
        crop: Boolean,
        write: suspend (begin: () -> Boolean) -> MineResult?,
    ) {
        val key = WordMine.key(expr, reading)
        val entry = if (forceOpen) null else WordMine.begin(key) { if (optimistic) host.setExisting(expr, false) }
        if (optimistic) {
            host.setExisting(expr, true)
            host.paint()
        }
        suspend fun guarded() {
            if (entry != null) entry.ran = true
            if (entry?.cancelled == true) { WordMine.drop(key, entry); return }
            var answer: MineResult? = null
            try {
                val written = write { entry == null || entry.start() }
                if (written != null) withContext(main) { handle(written, expr, crop) }
                answer = written
            } finally {
                val ok = answer is MineResult.Added || answer is MineResult.Duplicate || answer is MineResult.Open
                if (entry != null) {
                    WordMine.finish(key, entry, ok, (answer as? MineResult.Added)?.undoId)
                    if (!ok && optimistic && !entry.cancelled) withContext(NonCancellable + main) {
                        host.setExisting(expr, false)
                        host.clearColours()
                    }
                }
            }
        }
        val taken = submit({ job -> if (entry != null) WordMine.attach(key, entry, job) }) { guarded() }
        if (!taken) {
            if (entry != null) WordMine.drop(key, entry)
            if (optimistic) { host.setExisting(expr, false); host.clearColours() }
        }
    }
}
