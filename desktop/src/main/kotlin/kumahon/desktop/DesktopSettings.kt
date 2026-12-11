package kumahon.desktop

import chimahon.anilist.SeriesLinker
import chimahon.settings.SettingsSync
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean

class DesktopSettings(dir: File, device: () -> String, now: () -> Long = System::currentTimeMillis) {
    private val file = File(dir, "settings.json")
    private val sync = SettingsSync(SettingsSync.DESKTOP, File(dir, "settings-sync.json"), device, now)

    @Synchronized fun values(): Map<String, Any?> =
        runCatching { JSONObject(file.readText()).let { o -> o.keys().asSequence().associateWith { o.get(it) } } }.getOrDefault(emptyMap())

    val anilistToken: String? get() = values()["anilist_token"] as? String
    val realDebridToken: String? get() = values()["rd_token"] as? String

    @Synchronized fun put(req: JSONObject) { req.put(SettingsSync.PART, sync.outgoing(values())) }

    @Synchronized fun take(answer: JSONObject): Set<String> {
        return sync.incoming(answer.optJSONObject(SettingsSync.PART), values()) { changes ->
            val o = JSONObject(values())
            for ((k, v) in changes) if (v == null) o.remove(k) else o.put(k, v)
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
