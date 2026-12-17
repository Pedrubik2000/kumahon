package kumahon.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import chimahon.reader.PageBookmarkLogic
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

const val DIM_MIN = 30

class ReaderPrefs(private val file: File) {
    private val saved = runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())
    var brightness by mutableStateOf(saved.optInt("brightness", 100).coerceIn(DIM_MIN, 100))
        private set
    var grey by mutableStateOf(saved.optBoolean("grey"))
        private set
    var invert by mutableStateOf(saved.optBoolean("invert"))
        private set
    var fitWidth by mutableStateOf(saved.optBoolean("fitWidth"))
        private set
    var sharper by mutableStateOf(saved.optBoolean("sharper"))
        private set
    var sharperModel by mutableStateOf(sharperModel(saved.optString("sharperModel").ifEmpty { null }))
        private set
    var hayai by mutableStateOf(saved.optBoolean("hayai", true))
        private set
    val sharperDir: File get() = File(file.absoluteFile.parentFile, "sharper")
    private val marks = mutableStateMapOf<String, Set<Int>>().apply {
        saved.optJSONObject("bookmarks")?.let { o -> o.keys().forEach { put(it, PageBookmarkLogic.parse(o.optString(it))) } }
    }

    fun light(brightness: Int = this.brightness, grey: Boolean = this.grey, invert: Boolean = this.invert) {
        this.brightness = brightness.coerceIn(DIM_MIN, 100)
        this.grey = grey
        this.invert = invert
        save()
    }

    fun fitWidth(on: Boolean) {
        fitWidth = on
        save()
    }

    fun sharper(on: Boolean) {
        sharper = on
        save()
    }

    fun hayai(on: Boolean) {
        hayai = on
        save()
    }

    fun useModel(m: String) {
        sharperModel = sharperModel(m)
        save()
    }

    fun bookmarks(series: String, volume: String): Set<Int> = marks[key(series, volume)].orEmpty()

    fun toggle(series: String, volume: String, shown: List<Int>) {
        val k = key(series, volume)
        val (pages, _) = PageBookmarkLogic.toggle(marks[k].orEmpty(), shown)
        if (pages.isEmpty()) marks.remove(k) else marks[k] = pages
        save()
    }

    private fun key(series: String, volume: String) = "$series\u0000$volume"

    @Synchronized private fun save() = runCatching {
        val o = JSONObject().put("brightness", brightness).put("grey", grey).put("invert", invert).put("fitWidth", fitWidth).put("sharper", sharper).put("sharperModel", sharperModel).put("hayai", hayai)
            .put("bookmarks", JSONObject().apply { marks.forEach { (k, v) -> put(k, PageBookmarkLogic.encode(v)) } })
        val part = File(file.path + ".part")
        part.writeText(o.toString())
        Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }.onFailure { System.err.println("reader prefs: $it") }
}

fun lightFilter(brightness: Int, grey: Boolean, invert: Boolean): ColorFilter? {
    if (brightness >= 100 && !grey && !invert) return null
    val d = brightness / 100f
    val m = ColorMatrix(floatArrayOf(d, 0f, 0f, 0f, 0f, 0f, d, 0f, 0f, 0f, 0f, 0f, d, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
    if (invert) m *= ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f))
    if (grey) m *= ColorMatrix().apply { setToSaturation(0f) }
    return ColorFilter.colorMatrix(m)
}
