package chimahon.fetch

import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

@Serializable
class FetchFb(val source: Long, val url: String, val volumes: List<Int>)

@Serializable
class FetchJob(
    val id: String,
    val mediaId: Long,
    val title: String,
    val folder: String,
    val volumes: List<Int>,
    val source: Long,
    val link: String,
    val fallbacks: List<FetchFb> = emptyList(),
    val onDevice: Boolean = false,
    var state: State = State.QUEUED,
    var attempts: Int = 0,
    var error: String? = null,
    var delivered: List<Int> = emptyList(),
    var missing: List<Int> = emptyList(),
    var servedBy: Long? = null,
    var retryAt: Long = 0,
    val queuedAt: Long = 0,
    var finishedAt: Long = 0,
    var rdTorrent: String? = null,
    var rdLink: String? = null,
) {
    enum class State { QUEUED, RUNNING, FAILED, DONE }

    @kotlinx.serialization.Transient
    @Volatile
    var step: String = ""

    @kotlinx.serialization.Transient
    @Volatile
    var bytes: Long = 0

    @kotlinx.serialization.Transient
    @Volatile
    var total: Long = 0
}

class FetchQueue(private val file: File, private val now: () -> Long = System::currentTimeMillis) {
    private val json = Json { ignoreUnknownKeys = true }
    private var readOnly = false

    private fun load(): List<FetchJob> {
        if (!file.exists()) return emptyList()
        repeat(2) { attempt ->
            try {
                return json.decodeFromString<List<FetchJob>>(file.readText())
            } catch (e: SerializationException) {
                if (!file.renameTo(File(file.path + ".bad-" + now()))) readOnly = true
                return emptyList()
            } catch (e: IOException) {
                if (attempt == 0) Thread.sleep(RETRY_MS)
            }
        }
        readOnly = true
        return emptyList()
    }

    private val all: MutableList<FetchJob> = load().toMutableList()
        .onEach { if (it.state == FetchJob.State.RUNNING) it.state = FetchJob.State.QUEUED }
        .filterNot { it.state == FetchJob.State.DONE && now() - maxOf(it.finishedAt, it.queuedAt) > DAY_MS }.toMutableList()

    @Synchronized fun jobs(): List<FetchJob> = all.toList()

    @Synchronized fun add(job: FetchJob) { all += job; save() }

    @Synchronized fun next(): FetchJob? =
        all.firstOrNull { it.state == FetchJob.State.QUEUED && it.retryAt <= now() }?.also { it.state = FetchJob.State.RUNNING; it.step = "waiting"; save() }

    @Synchronized fun due(): Long? = all.filter { it.state == FetchJob.State.QUEUED }.minOfOrNull { it.retryAt }

    @Synchronized fun done(id: String, delivered: List<Int>, servedBy: Long?) = edit(id) {
        it.state = FetchJob.State.DONE; it.finishedAt = now(); it.error = null; it.delivered = delivered; it.missing = emptyList(); it.servedBy = servedBy
    }

    @Synchronized fun fail(id: String, message: String, delivered: List<Int> = emptyList(), missing: List<Int> = emptyList(), final: Boolean = false) = edit(id) {
        it.attempts++
        it.delivered = delivered
        it.missing = missing
        if (final || it.attempts >= MAX_ATTEMPTS) {
            it.state = FetchJob.State.FAILED
            it.error = "Needs attention: $message"
        } else {
            it.state = FetchJob.State.QUEUED
            it.error = message
            it.retryAt = now() + BACKOFF_MS * it.attempts
        }
    }

    @Synchronized fun retry(id: String) = edit(id) {
        it.state = FetchJob.State.QUEUED; it.attempts = 0; it.error = null; it.retryAt = 0
    }

    @Synchronized fun remove(id: String) { if (all.removeAll { it.id == id }) save() }

    @Synchronized fun removeIfNotRunning(id: String): Boolean {
        val job = all.firstOrNull { it.id == id } ?: return false
        if (job.state == FetchJob.State.RUNNING) return false
        all.remove(job)
        save()
        return true
    }

    @Synchronized fun stall(id: String) {
        all.firstOrNull { it.id == id }?.let {
            it.state = FetchJob.State.QUEUED
            it.retryAt = now() + BACKOFF_MS
        }
    }

    @Synchronized fun update(id: String, change: (FetchJob) -> Unit) = edit(id, change)

    private fun edit(id: String, change: (FetchJob) -> Unit) {
        all.firstOrNull { it.id == id }?.let { change(it); save() }
    }

    private fun save() {
        if (readOnly) return
        file.parentFile?.mkdirs()
        val part = File(file.path + ".part")
        part.writeText(json.encodeToString(all.toList()))
        Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    companion object {
        const val MAX_ATTEMPTS = 3
        const val BACKOFF_MS = 30_000L
        const val RETRY_MS = 500L
        const val DAY_MS = 24 * 60 * 60 * 1000L
    }
}
