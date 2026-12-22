package kumahon.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chimahon.anilist.SeriesLinker
import chimahon.settings.KumahonSettings
import chimahon.settings.SharedHome
import kumahub.settings.SettingsSync
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean

class DesktopSettings(private val dir: File, device: () -> String, now: () -> Long = System::currentTimeMillis) {
    val reading = chimahon.anilist.ReadingStore(File(dir, "read1.json"), now).also { it.changed = { changed() } }
    private val file = File(dir, "settings.json")
    private val sync = KumahonSettings.sync(KumahonSettings.DESKTOP, File(dir, "settings-sync.json"), device, now)

    @Synchronized fun values(): Map<String, Any?>? = if (!file.exists()) emptyMap() else
        runCatching { JSONObject(file.readText()).let { o -> o.keys().asSequence().associateWith { o.get(it) } } }.getOrNull()

    private val homeFile = File(dir, "home-shared.json")
    private var homeRaw: Map<String, String> = runCatching { JSONObject(homeFile.readText()).let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }.getOrDefault(emptyMap())
    var home by mutableStateOf(homeRaw.values.mapNotNull(SharedHome::decode))
        private set

    private fun takeHome(part: JSONObject?) {
        val next = homeRaw + KumahonSettings.homeParts(part)
        if (next == homeRaw) return
        homeRaw = next
        home = next.values.mapNotNull(SharedHome::decode)
        runCatching { replace(homeFile, JSONObject(next).toString()) }.onFailure { System.err.println("shared home save: $it") }
    }

    private val loggedOut get() = File(dir, "anilist-logged-out")

    val anilistToken: String? get() = if (loggedOut.exists()) null else values()?.get("anilist_token") as? String
    val realDebridToken: String? get() = values()?.get("rd_token") as? String

    @Volatile var changed: () -> Unit = {}

    @Synchronized fun part(): JSONObject = reading.outgoing(sync.outgoing(checkNotNull(values()) { "settings.json is unreadable" }))

    @Synchronized fun put(req: JSONObject) { values()?.let { req.put(SettingsSync.PART, reading.outgoing(sync.outgoing(it))) } }

    fun take(answer: JSONObject): Set<String> = takePart(answer.optJSONObject(SettingsSync.PART))

    @Synchronized fun takePart(part: JSONObject?): Set<String> {
        reading.incoming(part)
        takeHome(part)
        val have = values() ?: return emptySet()
        return sync.incoming(part, have) { changes ->
            write(have, changes)
            emptySet()
        }
    }

    fun setAnilistToken(token: String): Boolean {
        synchronized(this) {
            write(values() ?: return false, mapOf("anilist_token" to token))
            loggedOut.delete()
        }
        changed()
        return true
    }

    fun logOutHere() { loggedOut.writeText("1") }

    private fun write(have: Map<String, Any?>, changes: Map<String, Any?>) {
        val o = JSONObject(have)
        for ((k, v) in changes) { if (v == null) o.remove(k) else o.put(k, v) }
        replace(file, o.toString())
    }

    private fun replace(to: File, text: String) {
        val part = File(to.path + ".part")
        part.writeText(text)
        Files.move(part.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }
}

private val linksLock = Any()

fun saveLinks(links: File, have: JSONObject) {
    val part = File(links.path + ".part")
    part.writeText(have.toString())
    Files.move(part.toPath(), links.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
}

fun linkSeries(links: File, series: String, mediaId: Long) = synchronized(linksLock) {
    val have = runCatching { JSONObject(links.readText()) }.getOrDefault(JSONObject())
    saveLinks(links, have.put(series, mediaId))
}

class LinkFiller(private val links: File, private val linker: SeriesLinker) {
    private val tried = HashSet<String>()
    private val busy = AtomicBoolean(false)

    suspend fun fill(series: List<String>): Int {
        if (!busy.compareAndSet(false, true)) return 0
        try {
            val before = runCatching { JSONObject(links.readText()) }.getOrDefault(JSONObject())
            val found = LinkedHashMap<String, Long>()
            for (s in series.filter { before.optLong(it) <= 0 && it !in tried }) {
                val id = try { linker.idFor(s) } catch (e: Exception) { break }
                tried += s
                if (id != null) found[s] = id
            }
            return synchronized(linksLock) {
                val have = runCatching { JSONObject(links.readText()) }.getOrDefault(JSONObject())
                val fresh = found.filterKeys { have.optLong(it) <= 0 }
                fresh.forEach { (k, v) -> have.put(k, v) }
                if (fresh.isNotEmpty()) saveLinks(links, have)
                fresh.size
            }
        } finally {
            busy.set(false)
        }
    }
}
