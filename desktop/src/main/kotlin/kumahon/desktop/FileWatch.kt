package kumahon.desktop

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

class FileWatch(private val file: File, private val changed: () -> Unit) {
    private var last = stamp()
    private var timer: ScheduledExecutorService? = null

    private fun stamp() = file.lastModified() to file.length()

    @Synchronized fun check(): Boolean {
        val now = stamp()
        if (now == last) return false
        last = now
        changed()
        return true
    }

    @Synchronized fun start(everyMs: Long = 1_500) {
        if (timer != null) return
        timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "kumahon-file-watch").apply { isDaemon = true } }
            .also { it.scheduleWithFixedDelay({ runCatching { check() } }, everyMs, everyMs, TimeUnit.MILLISECONDS) }
    }

    @Synchronized fun stop() {
        timer?.shutdownNow()
        timer = null
    }
}
