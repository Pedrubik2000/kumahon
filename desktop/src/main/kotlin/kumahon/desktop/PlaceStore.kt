package kumahon.desktop

import chimahon.srs.Places
import chimahon.volume.ChapterRecognition
import kumahub.srs.SyncProtocol
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

fun volumeOf(series: String, volume: String): Double = ChapterRecognition.parseChapterNumber(series, volume).toFloat().toDouble()

class Place(val volume: Double, val page: Int, val at: Long)

class PlaceStore(private val file: File, private val links: File, private val now: () -> Long = System::currentTimeMillis) {
    private val mine = HashMap<String, JSONObject>()
    @Volatile var flush: () -> Unit = {}
    @Volatile private var hub: Map<String, SyncProtocol.Newest> = emptyMap()

    init {
        runCatching { JSONObject(file.readText()).let { o -> for (k in o.keys()) mine[k] = o.getJSONObject(k) } }
    }

    fun mediaId(series: String): Long? =
        runCatching { JSONObject(links.readText()).optLong(series) }.getOrDefault(0L).takeIf { it > 0 }

    fun key(series: String): String? = SyncProtocol.itemKey(mediaId(series), series)

    @Volatile var version = 0
        private set

    fun last(series: String, links: Map<String, Long>): Place? = SyncProtocol.itemKey(links[series]?.takeIf { it > 0 }, series)?.let { k -> synchronized(this) { mine[k] } }?.let {
        Place(it.optDouble("vol", -1.0), it.optInt("page", 0), SyncProtocol.toMs(it.optLong("at")))
    }?.takeIf { it.volume >= 0 }

    @Synchronized fun record(series: String, volume: String, page: Int, pages: Int, damaged: String?): Boolean {
        val vol = volumeOf(series, volume)
        val k = key(series)
        if (damaged != null || k == null || vol < 0 || page !in 0 until pages) return false
        mine[k] = SyncProtocol.readPlace(vol, page, pages, now())
        version++
        val part = File(file.path + ".part")
        part.writeText(JSONObject(mine as Map<*, *>).toString())
        Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        return true
    }

    fun resume(series: String, volume: String, pages: Int): Int {
        val k = key(series) ?: return 0
        return Places.resume(listOf(synchronized(this) { mine[k] }, hub[k]?.place), volumeOf(series, volume), pages) ?: 0
    }
    @Synchronized fun send(): Pair<Map<String, JSONObject>, Map<String, JSONObject>> = HashMap(mine) to emptyMap()

    fun take(answer: JSONObject) {
        answer.optJSONObject("progress")?.let { hub = SyncProtocol.merged(it).read }
    }
}
