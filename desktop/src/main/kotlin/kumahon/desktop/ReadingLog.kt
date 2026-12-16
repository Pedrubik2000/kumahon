package kumahon.desktop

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

class ReadingLog(private val file: File, private val now: () -> Long = System::currentTimeMillis) {
    private val all = runCatching { JSONArray(file.readText()) }.getOrNull()
        ?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(ReadingSession::of) } }.orEmpty().toMutableList()

    @Synchronized fun sessions(): List<ReadingSession> = all.toList()

    fun open(series: String, volume: String) = Recorder(series, volume)

    @Synchronized private fun put(s: ReadingSession) {
        val i = all.indexOfFirst { it.start == s.start && it.series == s.series && it.volume == s.volume }
        if (i >= 0) all[i] = s else all += s
        runCatching {
            file.parentFile?.mkdirs()
            val part = File(file.path + ".part")
            part.writeText(JSONArray(all.map { it.json() }).toString())
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }.onFailure { System.err.println("reading log: $it") }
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
