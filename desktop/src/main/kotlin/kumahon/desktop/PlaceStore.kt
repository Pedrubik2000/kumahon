package kumahon.desktop

import chimahon.volume.ChapterRecognition
import kumahub.srs.SyncProtocol
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

fun volumeOf(series: String, volume: String): Double = ChapterRecognition.parseChapterNumber(series, volume).toFloat().toDouble()

class PlaceStore(private val file: File, private val links: File, private val now: () -> Long = System::currentTimeMillis) {
    private val mine = HashMap<String, JSONObject>()
    @Volatile var flush: () -> Unit = {}
    @Volatile private var hub: Map<String, SyncProtocol.Newest> = emptyMap()

    init {
        runCatching { JSONObject(file.readText()).let { o -> for (k in o.keys()) mine[k] = o.getJSONObject(k) } }
    }

    fun key(series: String): String? =
        SyncProtocol.itemKey(runCatching { JSONObject(links.readText()).optLong(series) }.getOrDefault(0L), series)

    @Synchronized fun record(series: String, volume: String, page: Int, pages: Int, damaged: String?): Boolean {
        val vol = volumeOf(series, volume)
        val k = key(series)
        if (damaged != null || k == null || vol < 0 || page !in 0 until pages) return false
        mine[k] = SyncProtocol.readPlace(vol, page, pages, now())
        val part = File(file.path + ".part")
        part.writeText(JSONObject(mine as Map<*, *>).toString())
        Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        return true
    }

    fun resume(series: String, volume: String, pages: Int): Int {
        val k = key(series) ?: return 0
        val vol = volumeOf(series, volume)
        val p = listOfNotNull(synchronized(this) { mine[k] }, hub[k]?.place)
            .filter { it.optDouble("vol", -1.0) == vol }
            .maxByOrNull { SyncProtocol.toMs(it.optLong("at")) } ?: return 0
        val page = p.optInt("page", -1)
        return if (p.optInt("pages", pages) == pages && page in 0 until pages) page else 0
    }
    @Synchronized fun send(): Pair<Map<String, JSONObject>, Map<String, JSONObject>> = HashMap(mine) to emptyMap()

    fun take(answer: JSONObject) {
        answer.optJSONObject("progress")?.let { hub = SyncProtocol.merged(it).read }
    }
}
