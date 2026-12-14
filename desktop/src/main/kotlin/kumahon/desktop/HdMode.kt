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
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.IntOffset
import java.io.File

fun hdExtension(): File? =
    listOfNotNull(
        System.getProperty("kumahon.hdext"),
        System.getProperty("compose.application.resources.dir")?.let { File(it, "hachidori-ext").path },
        System.getProperty("jpackage.app-path")?.let { File(File(it).parentFile, "hachidori-ext").path },
    )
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

class HdMode(private val data: File, private val ext: File?, private val jcef: File = File(PcStore.defaultDir().parentFile, "jcef"), private val cards: KumapieCards? = null, private val store: () -> PcBackend) {
    val pc = HachidoriPc().also { it.log = { m -> System.err.println("hachidori: $m") } }
    var on by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var showing by mutableStateOf(false)
        private set
    var match by mutableStateOf<Pair<OcrHit, Int>?>(null)
        private set
    @Volatile private var engine: PcBackend? = null
    private var keys: java.awt.event.AWTEventListener? = null
    private val lookups = java.util.concurrent.ThreadPoolExecutor(1, 1, 0, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.ArrayBlockingQueue(1), { r -> Thread(r, "hd-match").apply { isDaemon = true } }, java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy())
    var frame by mutableStateOf<Pair<androidx.compose.ui.graphics.ImageBitmap, java.awt.Rectangle>?>(null)
        private set
    var over by mutableStateOf(false)
    var hand by mutableStateOf(false)
        private set
    @Volatile private var page: (() -> ByteArray?)? = null
    @Volatile private var started = false
    @Volatile private var shownKey: String? = null

    init {
        pc.scenePicture = { page?.invoke()?.let(::sceneJpeg) }
        pc.sceneAudio = { null }
        pc.wordAudio = chimahon.audio.KumapieAudio.URL
        pc.onPopupShown = { showing = true }
        pc.onPopupHidden = { showing = false; match = null; javax.swing.SwingUtilities.invokeLater { frame = null; over = false; shownKey = null } }
        pc.onPopupFrame = { bgra, at ->
            val info = org.jetbrains.skia.ImageInfo(at.width, at.height, org.jetbrains.skia.ColorType.BGRA_8888, org.jetbrains.skia.ColorAlphaType.PREMUL)
            val image = Image.makeRaster(info, bgra, at.width * 4).toComposeImageBitmap()
            javax.swing.SwingUtilities.invokeLater { if (showing) frame = image to at }
        }
        pc.onPopupCursor = { hand = it == CURSOR_HAND }
        pc.appAnki = cards?.let { c -> c::anki }
    }

    private fun work(block: () -> Unit) {
        busy = true
        problem = null
        try { block() } catch (e: Exception) { System.err.println("hachidori: $e"); problem = "Could not start Hachidori: ${e.message ?: e}" } finally { on = started && pc.enabled && (pc.popupComponent() ?: pc.popupEventSource()) != null; busy = false }
    }

    fun start() {
        if (ext == null) return
        work {
            started = true
            val s = store()
            engine = s
            pc.start(File(data, "hachidori-pc"), ext, s, jcef, osrPopup = false, app = "kumahon", imagePopup = true)
            if (keys == null) keys = java.awt.event.AWTEventListener { e ->
                val k = e as? java.awt.event.KeyEvent ?: return@AWTEventListener
                if (over && showing && k.keyCode != java.awt.event.KeyEvent.VK_ESCAPE) pc.popupForward(k, 0, 0)
            }.also { java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(it, java.awt.AWTEvent.KEY_EVENT_MASK) }
            presetAnki()
        }
    }

    fun set(value: Boolean) {
        if (!started) { problem = if (ext == null) "Hachidori is not installed next to kumahon.exe (hachidori-ext folder)." else "Hachidori is still starting. Try again in a moment."; return }
        work { pc.enabled = value }
        presetAnki()
    }

    fun presetAnki() {
        val c = cards ?: return
        Thread { synchronized(this) {
            val p = c.ankiPreset() ?: return@Thread
            pc.appAnki = if (p.optBoolean("anki")) null else c::anki
            val mark = File(data, "hachidori-pc/anki-preset")
            if (!pc.enabled || runCatching { mark.readText() }.getOrNull() == p.toString()) return@Thread
            val f = p.optJSONObject("fields") ?: return@Thread
            if (pc.presetAnki(p.getString("deck"), p.getString("model"), f.keys().asSequence().associateWith { f.getString(it) })) mark.writeText(p.toString())
        } }.apply { isDaemon = true }.start()
    }

    fun show(hit: OcrHit, at: Pair<Int, Int>, bytes: (Int) -> ByteArray): Boolean {
        if (showing && hit.key == shownKey) return true
        shownKey = hit.key
        page = { bytes(hit.page) }
        match = null
        if (!pc.showPopup(hit.sentence, hit.offset, at.first, at.second, true)) return false
        lookups.execute { if (shownKey == hit.key) matchLength(hit)?.let { n -> javax.swing.SwingUtilities.invokeLater { if (showing && shownKey == hit.key) match = hit to n } } }
        return true
    }

    private fun matchLength(hit: OcrHit): Int? {
        val text = hit.sentence.drop(hit.offset).ifEmpty { return null }
        val s = engine?.takeIf { on } ?: return null
        val reply = runCatching { org.json.JSONObject(s.call("hdw_lookup", org.json.JSONArray(listOf(text, "16", "16", "{\"language\":\"ja\"}")).toString())) }.getOrNull()
        return reply?.optJSONArray("results")?.optJSONObject(0)?.optString("matched")?.length?.takeIf { it > 0 }
    }

    fun hide() = pc.hidePopup()

    private var settings: javax.swing.JFrame? = null

    fun openSettings() = javax.swing.SwingUtilities.invokeLater {
        settings?.let { it.toFront(); return@invokeLater }
        val c = pc.settingsComponent() ?: return@invokeLater
        settings = javax.swing.JFrame("Hachidori settings").apply {
            contentPane.add(c)
            setSize(1000, 759)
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
        javax.swing.Timer(1_000) { settings?.takeIf { it.width == 1000 && it.height == 759 }?.setSize(1000, 760) }.apply { isRepeats = false; start() }
    }

    fun dispose() {
        javax.swing.SwingUtilities.invokeLater { settings?.dispose() }
        keys?.let { java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(it) }
        lookups.shutdownNow()
        if (started) pc.dispose()
    }
}

private const val CURSOR_HAND = 2

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@androidx.compose.runtime.Composable
fun HdLayer(hd: HdMode, box: androidx.compose.ui.geometry.Size, density: Float, modifier: androidx.compose.ui.Modifier) {
    androidx.compose.runtime.LaunchedEffect(box) { if (box.width > 0) { hd.hide(); hd.pc.setViewport((box.width / density).toInt(), (box.height / density).toInt()) } }
    val (image, at) = hd.frame?.takeIf { hd.showing } ?: return
    fun send(e: androidx.compose.ui.input.pointer.PointerEvent) {
        val awt = e.awtEventOrNull ?: return
        val p = e.changes.first().position
        hd.pc.popupForward(awt, ((at.x + p.x) / density).toInt(), ((at.y + p.y) / density).toInt())
        e.changes.forEach { it.consume() }
    }
    androidx.compose.foundation.Image(image, null, modifier.offset { IntOffset(at.x, at.y) }
        .size((at.width / density).dp, (at.height / density).dp)
        .pointerHoverIcon(if (hd.hand) PointerIcon.Hand else PointerIcon.Default)
        .onPointerEvent(PointerEventType.Enter) { hd.over = true; send(it) }
        .onPointerEvent(PointerEventType.Exit) { hd.over = false; send(it) }
        .onPointerEvent(PointerEventType.Move) { send(it) }
        .onPointerEvent(PointerEventType.Press) { send(it) }
        .onPointerEvent(PointerEventType.Release) { send(it) }
        .onPointerEvent(PointerEventType.Scroll) { send(it) })
}
