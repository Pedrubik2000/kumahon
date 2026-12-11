package kumahon.desktop

import chimahon.anilist.SeriesLinker
import chimahon.settings.DictOrder
import chimahon.settings.SettingsSync
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean

class DesktopSettings(dir: File, device: () -> String, now: () -> Long = System::currentTimeMillis, private val dictionaries: DictionaryStore? = null) {
    private val file = File(dir, "settings.json")
    private val sync = SettingsSync(SettingsSync.DESKTOP, File(dir, "settings-sync.json"), device, now, mapOf(DictOrder.KEY to DictOrder.EMPTY))

    @Synchronized fun values(): Map<String, Any?>? = if (!file.exists()) emptyMap() else
        runCatching { JSONObject(file.readText()).let { o -> o.keys().asSequence().associateWith { o.get(it) } } }.getOrNull()

    val anilistToken: String? get() = values()?.get("anilist_token") as? String
    val realDebridToken: String? get() = values()?.get("rd_token") as? String

    private fun dictValues(): Map<String, Any?> = dictionaries?.let { mapOf(DictOrder.KEY to DictOrder.outgoing(sync.recorded(DictOrder.KEY) as? String, it.entries().filter { e -> !e.missing }.map { e -> DictOrder.Dict(e.title, enabled = e.enabled, id = e.name) })) }.orEmpty()

    @Synchronized fun put(req: JSONObject) { values()?.let { req.put(SettingsSync.PART, sync.outgoing(it + dictValues())) } }

    private fun applyOrder(order: String?) {
        val store = dictionaries ?: return
        val here = store.entries().map { DictOrder.Dict(it.title, enabled = it.enabled, id = it.name) }
        val all = DictOrder.keepOneOn(DictOrder.apply(here + DictOrder.missingFrom(here, order), order)) { d -> store.entries().any { it.name == d.id && !it.missing } }
        store.setState(all.map { it.id }, all.filter { !it.enabled }.map { it.id }.toSet())
    }

    @Synchronized fun take(answer: JSONObject): Set<String> {
        val have = values() ?: return emptySet()
        return sync.incoming(answer.optJSONObject(SettingsSync.PART), have + dictValues()) { changes ->
            val o = JSONObject(have)
            for ((k, v) in changes) if (k == DictOrder.KEY) applyOrder(v as? String) else if (v == null) o.remove(k) else o.put(k, v)
            val part = File(file.path + ".part")
            part.writeText(o.toString())
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            emptySet()
        }
    }
}

class LinkFiller(private val links: File, private val linker: SeriesLinker) {
    private val tried = HashSet<String>()
    private val busy = AtomicBoolean(false)

    suspend fun fill(series: List<String>): Int {
        if (!busy.compareAndSet(false, true)) return 0
        try {
            val have = runCatching { JSONObject(links.readText()) }.getOrDefault(JSONObject())
            var added = 0
            for (s in series.filter { have.optLong(it) <= 0 && it !in tried }) {
                val id = try { linker.idFor(s) } catch (e: Exception) { break }
                tried += s
                if (id != null) { have.put(s, id); added++ }
            }
            if (added > 0) {
                val part = File(links.path + ".part")
                part.writeText(have.toString())
                Files.move(part.toPath(), links.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            }
            return added
        } finally {
            busy.set(false)
        }
    }
}
