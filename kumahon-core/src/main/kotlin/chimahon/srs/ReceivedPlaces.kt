package chimahon.srs

import kumahub.srs.SyncProtocol
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class ReceivedPlaces(private val file: File, private val log: (String) -> Unit = {}) {
    @Volatile private var hub: Map<String, JSONObject> = emptyMap()
    @Volatile private var applied: Map<String, Long> = emptyMap()
    @Volatile private var lastAt: Map<String, Long> = emptyMap()

    init {
        runCatching {
            val o = JSONObject(file.readText())
            hub = o.getJSONObject("places").let { p -> p.keys().asSequence().associateWith { p.getJSONObject(it) } }
            applied = o.getJSONObject("applied").let { a -> a.keys().asSequence().associateWith { a.getLong(it) } }
            lastAt = o.optJSONObject("at")?.let { a -> a.keys().asSequence().associateWith { a.getLong(it) } }.orEmpty()
        }
    }

    fun of(key: String?): JSONObject? = key?.let { hub[it] }

    fun readAt(key: String?): Long? = key?.let { lastAt[it] }

    fun applied(key: String, vol: Double): Long = applied["$key|$vol"] ?: 0L

    @Synchronized fun claim(key: String, vol: Double, at: Long) {
        applied = applied + ("$key|$vol" to SyncProtocol.toMs(at))
        save()
    }

    @Synchronized fun take(answer: JSONObject, own: String) {
        val progress = answer.optJSONObject("progress") ?: return
        val others = JSONObject()
        val at = HashMap<String, Long>()
        for (d in progress.keys()) {
            if (d == own) continue
            val read = progress.optJSONObject(d)?.optJSONObject("read") ?: continue
            for (k in read.keys()) read.optJSONObject(k)?.optLong("at")?.takeIf { it > 0 }?.let { at.merge(k, SyncProtocol.toMs(it), ::maxOf) }
            val kept = JSONObject()
            for (k in read.keys()) read.optJSONObject(k)?.takeIf { it.has("pages") }?.let { kept.put(k, it) }
            others.put(d, JSONObject().put("read", kept))
        }
        hub = SyncProtocol.merged(others).read.mapValues { it.value.place }
        lastAt = at
        save()
    }

    private fun save() {
        runCatching {
            file.parentFile?.mkdirs()
            val part = File(file.path + ".part")
            part.writeText(JSONObject().put("places", JSONObject(hub as Map<*, *>)).put("applied", JSONObject(applied as Map<*, *>)).put("at", JSONObject(lastAt as Map<*, *>)).toString())
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }.onFailure { log("hub places not saved: $it") }
    }
}
