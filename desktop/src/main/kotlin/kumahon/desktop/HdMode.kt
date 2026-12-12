package kumahon.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.pedrubik2000.hachidori.HachidoriPc
import io.github.pedrubik2000.hachidori.PcBackend
import io.github.pedrubik2000.hachidori.PcStore
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.io.File

fun hdExtension(): File? =
    listOfNotNull(System.getProperty("kumahon.hdext"), System.getProperty("jpackage.app-path")?.let { File(File(it).parentFile, "hachidori-ext").path })
        .map(::File).firstOrNull { File(it, "manifest.json").isFile }

fun sceneJpeg(bytes: ByteArray, max: Int = 1280): ByteArray? = runCatching {
    val img = Image.makeFromEncoded(bytes)
    val k = minOf(1f, max.toFloat() / maxOf(img.width, img.height))
    val w = (img.width * k).toInt().coerceAtLeast(1)
    val h = (img.height * k).toInt().coerceAtLeast(1)
    Surface.makeRasterN32Premul(w, h).use { s ->
        s.canvas.drawImageRect(img, Rect.makeWH(img.width.toFloat(), img.height.toFloat()), Rect.makeWH(w.toFloat(), h.toFloat()), FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE), null, true)
        s.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 85)?.bytes
    }
}.getOrNull()

class HdMode(private val data: File, private val ext: File?, private val store: () -> PcBackend) {
    val pc = HachidoriPc().also { it.log = { m -> System.err.println("hachidori: $m") } }
    var on by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var showing by mutableStateOf(false)
        private set
    @Volatile private var page: (() -> ByteArray?)? = null
    private var started = false
    private var shownKey: String? = null

    init {
        pc.scenePicture = { page?.invoke()?.let(::sceneJpeg) }
        pc.sceneAudio = { null }
        pc.onPopupShown = { showing = true }
        pc.onPopupHidden = { showing = false }
    }

    private fun work(block: () -> Unit) {
        busy = true
        problem = null
        try { block() } catch (e: Exception) { System.err.println("hachidori: $e"); problem = "Could not start Hachidori: ${e.message ?: e}" } finally { on = started && pc.enabled; busy = false }
    }

    fun start() {
        if (ext == null) return
        work {
            pc.start(File(data, "hachidori-pc"), ext, store(), File(PcStore.defaultDir().parentFile, "jcef"), app = "kumahon")
            started = true
        }
    }

    fun set(value: Boolean) {
        if (!started) { problem = "Hachidori is not installed next to kumahon.exe (hachidori-ext folder)."; return }
        work { pc.enabled = value }
    }

    fun show(hit: OcrHit, x: Int, y: Int, bytes: (Int) -> ByteArray): Boolean {
        if (showing && hit.key == shownKey) return true
        shownKey = hit.key
        page = { bytes(hit.page) }
        return pc.showPopup(hit.sentence, hit.offset, x, y, true)
    }

    fun hide() = pc.hidePopup()

    fun dispose() { if (started) pc.dispose() }
}
