package chimahon.anilist

import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject

object Edition {
    fun local(source: String, order: String, original: () -> java.io.InputStream): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(source.toByteArray())
        digest.update(0.toByte())
        digest.update(order.toByteArray())
        digest.update(0.toByte())
        original().use { input ->
            val bytes = ByteArray(65536)
            var total = 0L
            while (true) {
                val count = input.read(bytes)
                if (count < 0) break
                digest.update(bytes, 0, count)
                total += count
            }
            check(total > 0)
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    fun prefix(n: Int, count: Int, original: (Int) -> ByteArray): String? {
        if (n !in 1..count) return null
        val hash = MessageDigest.getInstance("SHA-256")
        hash.update("kh-pages-v1".toByteArray(Charsets.US_ASCII))
        hash.update(ByteBuffer.allocate(4).putInt(n).array())
        val page = MessageDigest.getInstance("SHA-256")
        for (i in 0 until n) {
            val bytes = original(i)
            if (bytes.isEmpty()) return null
            hash.update(page.digest(bytes))
        }
        return hash.digest().joinToString("") { "%02x".format(it) }
    }
}

@Serializable
data class Boundary(
    val volume: Int = 0,
    val page: Int = 0,
    val prefix: String? = null,
    val chapter: String? = null,
    val source: String? = null,
) {
    fun allowsVolume(number: Int?, at: Int, proof: String?, original: Boolean = false): Boolean {
        if (number == null || number <= 0 || at <= 0) return false
        if (number < volume) return true
        if (chapter != null || number != volume || at > page) return false
        return original || (prefix != null && prefix == proof)
    }

    fun allowsChapter(number: String, mappedVolume: Int?, extra: Boolean): Boolean {
        if (extra || chapter == null) return mappedVolume != null && mappedVolume in 1 until volume
        val n = number.toBigDecimalOrNull() ?: return false
        return n.signum() >= 0 && n <= (chapter.toBigDecimalOrNull() ?: return false)
    }
}

@Serializable
data class ReadingPause(val id: String, val created: Long, val until: Long, val limit: Boundary) {
    fun undoable(now: Long) = now >= created && now - created in 0..PaceLogic.UNDO_MS
}

data class ReadingTitle(
    val chapters: Boolean? = null,
    val enabled: Boolean? = null,
    val cadence: Cadence? = null,
    val pauses: List<ReadingPause> = emptyList(),
    val position: String? = null,
) {
    fun active(now: Long) = pauses.filter { it.until > now }
}

class ReadingStore(private val file: File, private val clock: () -> Long = System::currentTimeMillis) {
    private val root = "kumahon.read1."
    private val json = Json { ignoreUnknownKeys = true }
    private val saved = if (file.isFile) JSONObject(file.readText()) else JSONObject()
    private val writer = saved.optString("writer").ifBlank { UUID.randomUUID().toString() }
    private var anchors = saved.optJSONObject("anchors") ?: JSONObject()
    private var records = saved.optJSONObject("records") ?: JSONObject()
    val titles = MutableStateFlow(decode(records))
    @Volatile var changed: () -> Unit = {}

    fun title(id: Long) = titles.value[id] ?: ReadingTitle()

    private fun decode(data: JSONObject): Map<Long, ReadingTitle> {
        val keys = data.keys().asSequence().filter { it.startsWith(root) }.groupBy {
            it.removePrefix(root).substringBefore('.').toLongOrNull()
        }
        return keys.mapNotNull { (id, names) ->
            if (id == null || id == 0L) return@mapNotNull null
            val base = "$root$id."
            fun value(k: String) = data.optJSONObject(base + k)?.optString("v")
            val undos = names.filter { it.startsWith(base + "undo.") }.groupBy { it.removePrefix(base + "undo.").substringBefore('.') }
            val pauses = names.filter { it.startsWith(base + "pause.") }.mapNotNull { key ->
                runCatching { json.decodeFromString<ReadingPause>(data.getJSONObject(key).getString("v")) }.getOrNull()
                    ?.takeIf { it.created > 0 && it.until > it.created && key == base + "pause." + it.id }
            }.filterNot { pause ->
                undos[pause.id].orEmpty().any { key -> data.getJSONObject(key).optString("v").toLongOrNull()?.let(pause::undoable) == true }
            }.sortedBy { it.created }
            id to ReadingTitle(value("mode")?.let { it == "chapters" }, value("enabled")?.toBooleanStrictOrNull(),
                value("cadence")?.let { runCatching { json.decodeFromString<Cadence>(it) }.getOrNull() },
                pauses, value("position"))
        }.toMap()
    }

    @Synchronized
    fun hasAnchor(pause: ReadingPause) = anchors.has(pause.id)

    fun original(pause: ReadingPause, anchor: String?) =
        anchor != null && synchronized(this) { anchors.optString(pause.id) == anchor }

    @Synchronized
    private fun save(next: JSONObject, local: JSONObject = anchors) {
        val decoded = decode(next)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(JSONObject().put("writer", writer).put("records", next).put("anchors", local).toString())
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        anchors = local
        records = next
        titles.value = decoded
    }

    @Synchronized
    fun outgoing(part: JSONObject): JSONObject {
        for (k in records.keys()) if (!k.startsWith(root + "-")) part.put(k, records.getJSONObject(k))
        return part
    }

    @Synchronized
    fun incoming(part: JSONObject?) {
        if (part == null) return
        var next: JSONObject? = null
        for (k in part.keys()) {
            if (!k.startsWith(root) || (k.removePrefix(root).substringBefore('.').toLongOrNull() ?: 0) <= 0) continue
            val b = part.optJSONObject(k) ?: continue
            if (b.optString("v").isBlank() || b.optString("by").isBlank()) continue
            val t = b.optLong("t")
            val a = records.optJSONObject(k)
            if (a != null && (t < a.optLong("t") || t == a.optLong("t") && (t == 0L || b.optString("by") <= a.optString("by")))) continue
            if (next == null) next = JSONObject(records.toString())
            next.put(k, b)
        }
        next?.let(::save)
    }

    private fun put(id: Long, name: String, value: String, seed: Boolean = false, time: Long = clock(), anchor: String? = null) {
        synchronized(this) {
            val k = "$root$id.$name"
            val old = records.optJSONObject(k)
            if (seed && old != null) return
            val t = if (seed) -1L else maxOf(time, (old?.optLong("t") ?: 0L) + 1)
            val local = if (anchor == null) anchors else JSONObject(anchors.toString()).put(name.removePrefix("pause."), anchor)
            save(JSONObject(records.toString()).put(k, JSONObject().put("v", value).put("t", t).put("by", writer)), local)
        }
        changed()
    }

    fun mode(id: Long, chapters: Boolean, seed: Boolean = false) = put(id, "mode", if (chapters) "chapters" else "volumes", seed)
    fun enabled(id: Long, on: Boolean, seed: Boolean = false) = put(id, "enabled", on.toString(), seed)
    fun cadence(id: Long, c: Cadence, seed: Boolean = false) = put(id, "cadence", json.encodeToString(c), seed)
    fun position(id: Long, label: String, seed: Boolean = false) = put(id, "position", label, seed)

    fun pause(id: Long, limit: Boundary, cadence: Cadence, zone: ZoneId = ZoneId.systemDefault(), at: Long = clock(), anchor: String? = null): ReadingPause {
        require(cadence.ready)
        val until = PaceLogic.unlockAt(Instant.ofEpochMilli(at).atZone(zone), cadence).toInstant().toEpochMilli()
        val pause = ReadingPause(UUID.randomUUID().toString(), at, until, limit)
        put(id, "pause." + pause.id, json.encodeToString(pause), time = at, anchor = anchor)
        return pause
    }

    fun undo(id: Long, pause: ReadingPause) {
        val at = clock()
        if (pause.undoable(at) && pause in title(id).active(at)) put(id, "undo." + pause.id + "." + UUID.randomUUID(), at.toString(), time = at)
    }
}
