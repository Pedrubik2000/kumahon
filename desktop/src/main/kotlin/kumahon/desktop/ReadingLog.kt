package kumahon.desktop

import kumahub.stats.ReadingSessions.Session
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

const val PAGE_CAP_MS = 120_000L
const val PAGE_MIN_MS = 500L

data class ReadingSession(val start: Long, val series: String, val volume: String, val end: Long, val ms: Long, val chars: Int, val pages: Int) {
    fun json(): JSONObject = JSONObject().put("start", start).put("series", series).put("volume", volume).put("end", end)
        .put("ms", ms).put("chars", chars).put("pages", pages)

    companion object {
        fun of(o: JSONObject) = ReadingSession(o.optLong("start"), o.optString("series"), o.optString("volume"), o.optLong("end"), o.optLong("ms"), o.optInt("chars"), o.optInt("pages"))
    }
}

class ReadingLog(private val file: File, private val othersFile: File = File(file.path.removeSuffix(".json") + "-others.json"), private val now: () -> Long = System::currentTimeMillis) {
    private val all = runCatching { JSONArray(file.readText()) }.getOrNull()
        ?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(ReadingSession::of) } }.orEmpty().toMutableList()
    private val theirs = runCatching { JSONArray(othersFile.readText()) }.getOrNull()
        ?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> Session.of(o) } } }.orEmpty().associateBy { it.id }.toMutableMap()

    @Volatile var mediaOf: (String) -> Long? = { null }
    @Volatile var folderOf: (Long) -> String? = { null }

    @Synchronized fun sessions(): List<ReadingSession> = all.toList()

    @Synchronized fun others(): List<Session> = theirs.values.toList()

    fun everything(): List<ReadingSession> = sessions() + others().map { s ->
        ReadingSession(s.start, s.media?.let(folderOf) ?: s.title.ifEmpty { s.device }, s.volume, s.end, s.ms, s.chars, s.pages)
    }

    fun own(device: String): List<Session> = sessions().map { Session(device, it.start, it.end, it.ms, it.chars, it.pages, it.series, it.volume, mediaOf(it.series)) }

    @Synchronized fun take(incoming: List<Session>, device: String): Int {
        var n = 0
        for (s in incoming) {
            if (s.device == device) continue
            val had = theirs[s.id]
            if (had == null || s.end > had.end || (s.end == had.end && s != had)) { theirs[s.id] = s; n++ }
        }
        if (n > 0) save(othersFile, JSONArray(theirs.values.sortedBy { it.start }.map { it.json() }))
        return n
    }

    private fun save(f: File, data: JSONArray) = runCatching {
        f.parentFile?.mkdirs()
        val part = File(f.path + ".part")
        part.writeText(data.toString())
        Files.move(part.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }.onFailure { System.err.println("reading log: $it") }

    fun open(series: String, volume: String) = Recorder(series, volume)

    @Synchronized private fun put(s: ReadingSession) {
        val i = all.indexOfFirst { it.start == s.start && it.series == s.series && it.volume == s.volume }
        if (i >= 0) all[i] = s else all += s
        save(file, JSONArray(all.map { it.json() }))
    }

    inner class Recorder(private val series: String, private val volume: String) {
        private val start = now()
        private val counted = HashSet<Int>()
        private var shown: List<Int> = emptyList()
        private var since = start
        private var ms = 0L
        private var chars = 0
        private var pages = 0

        @Synchronized fun view(next: List<Int>, charsOf: (Int) -> Int) {
            if (next == shown) return
            close(charsOf)
            shown = next
        }

        @Synchronized fun close(charsOf: (Int) -> Int) {
            val t = now()
            val spent = minOf(t - since, PAGE_CAP_MS)
            since = t
            val fresh = shown.filter { it !in counted }
            if (spent <= PAGE_MIN_MS || fresh.isEmpty()) return
            counted += fresh
            ms += spent
            chars += fresh.sumOf(charsOf)
            pages += fresh.size
            put(ReadingSession(start, series, volume, t, ms, chars, pages))
        }
    }
}
