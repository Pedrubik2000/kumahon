package chimahon.nearby

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class NearbyTransfers(private val file: File, private val keep: Int = 20) {
    data class Item(
        val id: String,
        val title: String,
        val vol: Int,
        val device: String,
        val incoming: Boolean,
        val bytes: Long,
        val total: Long,
        val at: Long,
        val running: Boolean,
    )

    private var items: List<Item> = load()
    private var listener: (List<Item>) -> Unit = {}

    @Synchronized fun recent(n: Int = keep): List<Item> = items.take(n)

    @Synchronized fun onChange(block: (List<Item>) -> Unit) { listener = block }

    @Synchronized fun begin(title: String, vol: Int, device: String, incoming: Boolean, total: Long, now: Long = System.currentTimeMillis()): String {
        val id = "$now-$vol-${items.size}"
        set(listOf(Item(id, title, vol, device, incoming, 0, total, now, incoming)) + items, save = !incoming)
        return id
    }

    @Synchronized fun progress(id: String, bytes: Long) = set(items.map { if (it.id == id) it.copy(bytes = bytes) else it }, save = false)

    @Synchronized fun end(id: String, ok: Boolean, now: Long = System.currentTimeMillis()) {
        set(items.mapNotNull { if (it.id != id) it else if (ok) it.copy(running = false, bytes = it.total, at = now) else null }, save = true)
    }

    private fun set(list: List<Item>, save: Boolean) {
        items = list.take(keep)
        if (save) runCatching { write() }
        listener(items)
    }

    private fun write() {
        file.absoluteFile.parentFile?.mkdirs()
        val a = JSONArray()
        items.filter { !it.running }.forEach {
            a.put(JSONObject().put("id", it.id).put("title", it.title).put("vol", it.vol).put("device", it.device).put("in", it.incoming)
                .put("bytes", it.bytes).put("total", it.total).put("at", it.at))
        }
        file.writeText(a.toString())
    }

    private fun load(): List<Item> = runCatching {
        val a = JSONArray(file.readText())
        List(a.length()) { a.getJSONObject(it) }.map {
            Item(it.getString("id"), it.getString("title"), it.getInt("vol"), it.getString("device"), it.getBoolean("in"), it.getLong("bytes"), it.getLong("total"), it.getLong("at"), false)
        }
    }.getOrDefault(emptyList())

    companion object {
        fun ago(then: Long, now: Long): String {
            val min = ((now - then) / 60_000).coerceAtLeast(0)
            return when {
                min < 1 -> "just now"
                min < 60 -> "$min min ago"
                min < 24 * 60 -> "${min / 60} h ago"
                else -> "${min / (24 * 60)} d ago"
            }
        }
    }
}
