package kumahon.desktop

import androidx.compose.runtime.mutableStateMapOf
import chimahon.anilist.AniListClient
import chimahon.anilist.PaceEngine
import chimahon.anilist.PaceRemote
import chimahon.anilist.PaceStorage
import chimahon.anilist.VolumeProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean

private fun saveAtomic(file: File, text: String) {
    val part = File(file.path + ".part")
    part.writeText(text)
    Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
}

class PaceFile(private val file: File) : PaceStorage {
    private val raw = HashMap<String, String>()

    init {
        runCatching { JSONObject(file.readText()).let { o -> for (k in o.keys()) raw[k] = o.getString(k) } }
    }

    @Synchronized override fun readAll() = raw.mapNotNull { (k, v) -> k.toLongOrNull()?.to(v) }.toMap()

    @Synchronized override fun write(key: Long, raw: String) {
        this.raw[key.toString()] = raw
        saveAtomic(file, JSONObject(this.raw as Map<*, *>).toString())
    }

    @Synchronized override fun backup(key: Long, raw: String, error: Throwable) {
        if (this.raw.putIfAbsent("bak_$key", raw) == null) saveAtomic(file, JSONObject(this.raw as Map<*, *>).toString())
    }
}

class VolumeOutbox(private val file: File, private val send: suspend (Long, Int) -> Unit) {
    private val todo = HashMap<Long, Int>()
    private val busy = AtomicBoolean(false)

    init {
        runCatching { JSONObject(file.readText()).let { o -> for (k in o.keys()) todo[k.toLong()] = o.getInt(k) } }
    }

    @Synchronized fun add(mediaId: Long, volume: Int) {
        todo[mediaId] = maxOf(todo[mediaId] ?: 0, volume)
        save()
    }

    @Synchronized fun pending(): Map<Long, Int> = HashMap(todo)

    @Synchronized private fun done(mediaId: Long, volume: Int) {
        if (todo[mediaId] == volume) {
            todo.remove(mediaId)
            save()
        }
    }

    private fun save() = saveAtomic(file, JSONObject(todo.mapKeys { it.key.toString() } as Map<*, *>).toString())

    suspend fun flush() {
        if (!busy.compareAndSet(false, true)) return
        try {
            for ((id, v) in pending()) {
                try { send(id, v) } catch (e: CancellationException) { throw e } catch (e: Exception) { return }
                done(id, v)
            }
        } finally {
            busy.set(false)
        }
    }
}

class PaceLink(val pace: PcPace, val mediaId: Long, val volume: Int?)

class PcPace(dir: File, private val client: AniListClient, private val token: () -> String?, private val mediaOf: (String) -> Long?, private val scope: CoroutineScope) {
    val progress = mutableStateMapOf<Long, Int>()
    @Volatile private var user = 0

    private val remote = object : PaceRemote {
        override fun cached(mediaId: Long) = progress[mediaId]

        override suspend fun live(mediaId: Long) = try {
            client.progressOf(mediaId)?.also { progress[mediaId] = it }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

        override suspend fun set(mediaId: Long, chapter: Int) = try {
            client.saveProgress(mediaId, chapter)
            progress[mediaId] = chapter
            true
        } catch (e: CancellationException) { throw e } catch (e: Exception) { false }
    }

    val engine = PaceEngine(scope, PaceFile(File(dir, "pace.json")), remote)

    private suspend fun userId(): Int = user.takeIf { it > 0 } ?: client.getCurrentUser().first.also { user = it }

    val outbox = VolumeOutbox(File(dir, "volumes-pending.json")) { id, v -> VolumeProgress.send(client, id, v, userId()) }

    fun link(series: String, volume: String): PaceLink? {
        val id = mediaOf(series)?.takeIf { token() != null } ?: return null
        return PaceLink(this, id, volumeOf(series, volume).toInt().takeIf { it >= 1 })
    }

    suspend fun open(mediaId: Long) {
        engine.loaded.await()
        remote.live(mediaId)
        engine.flush(mediaId, mediaId)
        outbox.flush()
    }

    fun finish(mediaId: Long, volume: Int) {
        outbox.add(mediaId, volume)
        scope.launch { outbox.flush() }
    }
}
