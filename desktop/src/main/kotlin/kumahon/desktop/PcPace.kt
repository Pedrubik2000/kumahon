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
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private fun saveAtomic(file: File, text: String) {
    val part = File(file.path + ".part")
    part.writeText(text)
    Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
}

private class Loaded(val obj: JSONObject?, val writable: Boolean)

private fun readObject(file: File): Loaded {
    if (!file.exists()) return Loaded(null, true)
    val text = try { file.readText() } catch (e: IOException) {
        System.err.println("pace read $file: $e")
        return Loaded(null, false)
    }
    return try { Loaded(JSONObject(text), true) } catch (e: JSONException) {
        val moved = runCatching { Files.move(file.toPath(), File(file.path + ".bad-" + System.currentTimeMillis()).toPath()) }.isSuccess
        Loaded(null, moved)
    }
}

private val pool = Executors.newSingleThreadExecutor { Thread(it, "pace-io").apply { isDaemon = true } }

fun awaitWrites() { pool.submit {}.get() }

private class LatestWriter(private val file: File, private val writable: Boolean) {
    private val latest = AtomicReference<String?>()

    fun put(text: String) {
        if (writable && latest.getAndSet(text) == null) pool.execute { drain() }
    }

    private fun drain() {
        val text = latest.getAndSet(null) ?: return
        repeat(2) { n ->
            try { saveAtomic(file, text); return } catch (e: Exception) { System.err.println("pace write: $e") }
            if (n == 0) Thread.sleep(200)
        }
    }
}

class PaceFile(file: File) : PaceStorage {
    private val raw = HashMap<String, String>()
    private val loaded = readObject(file)
    private val out = LatestWriter(file, loaded.writable)

    init {
        loaded.obj?.let { o ->
            for (k in o.keys()) {
                val v = o.opt(k)
                if (v is String) raw[k] = v else raw["bak_$k"] = v.toString()
            }
        }
    }

    private fun save() = out.put(JSONObject(raw as Map<*, *>).toString())

    @Synchronized override fun readAll() = raw.mapNotNull { (k, v) -> k.toLongOrNull()?.to(v) }.toMap()

    @Synchronized override fun write(key: Long, raw: String) {
        this.raw[key.toString()] = raw
        save()
    }

    @Synchronized override fun backup(key: Long, raw: String, error: Throwable) {
        if (this.raw.putIfAbsent("bak_$key", raw) == null) save()
    }
}

class VolumeOutbox(file: File, private val send: suspend (Long, Int) -> Unit) {
    private val todo = HashMap<Long, Int>()
    private val busy = AtomicBoolean(false)
    private val loaded = readObject(file)
    private val out = LatestWriter(file, loaded.writable)

    init {
        loaded.obj?.let { o -> for (k in o.keys()) runCatching { todo[k.toLong()] = o.getInt(k) } }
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

    private fun save() = out.put(JSONObject(todo.mapKeys { it.key.toString() } as Map<*, *>).toString())

    suspend fun flush() {
        val failed = HashMap<Long, Int>()
        while (true) {
            if (!busy.compareAndSet(false, true)) return
            try {
                while (true) {
                    val (id, v) = pending().entries.firstOrNull { failed[it.key] != it.value } ?: break
                    try { send(id, v); done(id, v) } catch (e: CancellationException) { throw e } catch (e: Exception) { failed[id] = v }
                }
            } finally {
                busy.set(false)
            }
            if (pending().none { failed[it.key] != it.value }) return
        }
    }
}

class PaceLink(val pace: PcPace, val mediaId: Long, val volume: Int?)

class PcPace(dir: File, private val client: AniListClient, private val token: () -> String?, private val mediaOf: (String) -> Long?, private val scope: CoroutineScope, private val sent: (Long, Int) -> Unit = { _, _ -> }, val reading: chimahon.anilist.ReadingStore = chimahon.anilist.ReadingStore(File(dir, "read1.json"))) {
    val progress = mutableStateMapOf<Long, Int>()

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

    val engine = PaceEngine(scope, PaceFile(File(dir, "pace.json")), remote, reading)

    val outbox = VolumeOutbox(File(dir, "volumes-pending.json")) { id, v -> VolumeProgress.send(client, id, v); sent(id, v) }

    fun link(series: String, volume: String): PaceLink? {
        val id = mediaOf(series) ?: return null
        return PaceLink(this, id, volumeOf(series, volume).toInt().takeIf { it >= 1 })
    }

    suspend fun open(mediaId: Long) {
        engine.loaded.await()
        if (token() == null) return
        remote.live(mediaId)
        engine.flush(mediaId, mediaId)
        outbox.flush()
    }

    fun finish(mediaId: Long, volume: Int) {
        outbox.add(mediaId, volume)
        scope.launch { outbox.flush() }
    }
}
