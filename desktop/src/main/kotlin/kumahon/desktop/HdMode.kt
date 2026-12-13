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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import java.io.File

fun hdExtension(): File? =
    listOfNotNull(
        System.getProperty("kumahon.hdext"),
        System.getProperty("compose.application.resources.dir")?.let { File(it, "hachidori-ext").path },
        System.getProperty("jpackage.app-path")?.let { File(File(it).parentFile, "hachidori-ext").path },
    )
        .map(::File).firstOrNull { File(it, "manifest.json").isFile }

private interface Win32Messages : com.sun.jna.Library {
    fun PeekMessageW(msg: com.sun.jna.Pointer, hwnd: com.sun.jna.Pointer?, min: Int, max: Int, remove: Int): Boolean
    fun TranslateMessage(msg: com.sun.jna.Pointer): Boolean
    fun DispatchMessageW(msg: com.sun.jna.Pointer): com.sun.jna.Pointer?
}

private const val PUMP_MS = 33
private const val PUMP_MAX = 200

fun startCefPump() {
    val user = com.sun.jna.Native.load("user32", Win32Messages::class.java)
    val msg = com.sun.jna.Memory(64)
    javax.swing.Timer(PUMP_MS) {
        repeat(PUMP_MAX) {
            if (!user.PeekMessageW(msg, null, 0, 0, 1)) return@Timer
            user.TranslateMessage(msg)
            user.DispatchMessageW(msg)
        }
    }.start()
}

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

class HdMode(private val data: File, private val ext: File?, private val jcef: File = File(PcStore.defaultDir().parentFile, "jcef"), private val store: () -> PcBackend) {
    val pc = HachidoriPc().also { it.log = { m -> System.err.println("hachidori: $m") } }
    var on by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var showing by mutableStateOf(false)
        private set
    var bounds by mutableStateOf<java.awt.Rectangle?>(null)
        private set
    @Volatile private var page: (() -> ByteArray?)? = null
    @Volatile private var started = false
    private var shownKey: String? = null

    init {
        pc.scenePicture = { page?.invoke()?.let(::sceneJpeg) }
        pc.sceneAudio = { null }
        pc.wordAudio = chimahon.audio.KumapieAudio.URL
        pc.onPopupShown = { showing = true }
        pc.onPopupHidden = { showing = false; bounds = null }
        pc.onPopupBounds = { bounds = it }
    }

    private fun work(block: () -> Unit) {
        busy = true
        problem = null
        try { block() } catch (e: Exception) { System.err.println("hachidori: $e"); problem = "Could not start Hachidori: ${e.message ?: e}" } finally { on = started && pc.enabled && pc.popupComponent() != null; busy = false }
    }

    fun start() {
        if (ext == null) return
        work {
            started = true
            pc.start(File(data, "hachidori-pc"), ext, store(), jcef, osrPopup = false, app = "kumahon")
            startCefPump()
        }
    }

    fun set(value: Boolean) {
        if (!started) { problem = if (ext == null) "Hachidori is not installed next to kumahon.exe (hachidori-ext folder)." else "Hachidori is still starting. Try again in a moment."; return }
        work { pc.enabled = value }
    }

    fun show(hit: OcrHit, at: Pair<Int, Int>, bytes: (Int) -> ByteArray): Boolean {
        if (showing && hit.key == shownKey) return true
        shownKey = hit.key
        if (!showing) bounds = null
        page = { bytes(hit.page) }
        return pc.showPopup(hit.sentence, hit.offset, at.first, at.second, true)
    }

    fun hide() = pc.hidePopup()

    private var settings: javax.swing.JFrame? = null

    fun openSettings() = javax.swing.SwingUtilities.invokeLater {
        settings?.let { it.toFront(); return@invokeLater }
        val c = pc.settingsComponent() ?: return@invokeLater
        settings = javax.swing.JFrame("Hachidori settings").apply {
            contentPane.add(c)
            setSize(1000, 760)
            setLocationRelativeTo(null)
            defaultCloseOperation = javax.swing.WindowConstants.DISPOSE_ON_CLOSE
            addWindowListener(object : java.awt.event.WindowAdapter() {
                override fun windowClosed(e: java.awt.event.WindowEvent?) {
                    settings = null
                    pc.closeSettings()
                }
            })
            isVisible = true
        }
        fun state(at: String) = System.err.println("hachidori: settings window $at: ${c.javaClass.name} displayable=${c.isDisplayable} showing=${c.isShowing} size=${c.width}x${c.height} frame=${settings?.isShowing}")
        state("0 s")
        for (ms in listOf(2_000, 15_000)) javax.swing.Timer(ms) { state("${ms / 1000} s") }.apply { isRepeats = false; start() }
    }

    fun dispose() {
        javax.swing.SwingUtilities.invokeLater { settings?.dispose() }
        if (started) pc.dispose()
    }
}

@androidx.compose.runtime.Composable
fun HdLayer(hd: HdMode, box: androidx.compose.ui.geometry.Size, density: Float, modifier: androidx.compose.ui.Modifier) {
    val panel = androidx.compose.runtime.remember(hd) { hd.pc.popupComponent() } ?: return
    androidx.compose.runtime.LaunchedEffect(box) { if (box.width > 0) hd.pc.setViewport((box.width / density).toInt(), (box.height / density).toInt()) }
    val r = hd.bounds?.takeIf { hd.showing } ?: java.awt.Rectangle(0, 0, 1, 1)
    androidx.compose.ui.awt.SwingPanel(
        factory = { panel },
        modifier = modifier.offset(r.x.dp, r.y.dp).size(r.width.dp, r.height.dp),
    )
}
