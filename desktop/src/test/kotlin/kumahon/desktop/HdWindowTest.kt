package kumahon.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.geometry.Rect
import chimahon.ocr.OcrTextBlock
import io.github.pedrubik2000.hachidori.PcStore
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.awt.Rectangle
import java.awt.Robot
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities

class HdWindowTest {
    private val out = System.getProperty("kumahon.window")?.takeIf { it.isNotBlank() }?.let(::File)
    private val ext = File("C:/dojo/work/hd-cef/ext")
    private val jcef = File("C:/dojo/work/hd-cef/jcef-bundle")
    private val zip = File("C:/dojo/work/hd-win/jp/jp-title.zip")
    private val rar = File("C:/dojo/work/kumahon/hanako/v1.rar")

    private fun until(ms: Long, ok: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (ok()) return true; Thread.sleep(100) }
        return ok()
    }

    private fun shot(win: ComposeWindow, name: String) {
        Thread.sleep(800)
        val b = win.bounds
        ImageIO.write(Robot().createScreenCapture(Rectangle(b.x, b.y, b.width, b.height)), "png", File(out, name))
    }

    @Test fun popupBoxOverTheReader() {
        assumeTrue(out != null && ext.isDirectory && jcef.isDirectory && zip.isFile && rar.isFile)
        val dir = File(out, "data").apply { deleteRecursively(); mkdirs() }
        val store = PcStore(File(dir, "dicts"), HachidoriHost.dll(dir), languages = HachidoriHost.languages(dir))
        val report = store.importZip(zip)
        println("import $report")
        assertTrue(report.getBoolean("success"), report.toString())
        val hd = HdMode(dir, ext, jcef) { store }
        hd.start()
        hd.set(true)
        assertTrue(hd.on, hd.problem ?: "not on")
        val pages = openVolume(rar, File(dir, "cache"))!!
        var reading by mutableStateOf(true)
        lateinit var win: ComposeWindow
        SwingUtilities.invokeAndWait {
            win = ComposeWindow().apply {
                setBounds(40, 40, 1280, 800)
                setContent { if (reading) ReaderView(pages, "hanako", "v1", {}, {}, 0, null, null, hd) }
                isVisible = true
            }
        }
        try {
            Thread.sleep(2000)
            val block = OcrTextBlock(0.6f, 0.2f, 0.7f, 0.5f, listOf("食べた"), vertical = true)
            val hit = OcrHit(block, "食べた", 0, "食べた", Rect(700f, 200f, 740f, 320f), true, 3, 0, 0)
            assertTrue(hd.show(hit, 700 to 200, pages::bytes))
            assertTrue(until(20_000) { hd.showing && hd.frame != null }, "no popup bounds")
            println("bounds ${hd.frame?.second}")
            shot(win, "hd-1-shown.png")
            hd.hide()
            assertTrue(until(5_000) { !hd.showing }, "still showing")
            shot(win, "hd-2-hidden.png")
            reading = false
            Thread.sleep(1500)
            reading = true
            Thread.sleep(1500)
            assertTrue(hd.show(OcrHit(block, "見る", 0, "見る", Rect(300f, 300f, 340f, 400f), true, 2, 0, 0), 300 to 300, pages::bytes))
            assertTrue(until(20_000) { hd.showing && hd.frame != null }, "no popup after leaving the reader")
            println("bounds again ${hd.frame?.second}")
            shot(win, "hd-3-again.png")
            assertNotNull(sceneJpeg(pages.bytes(0)))
        } finally {
            hd.dispose()
            SwingUtilities.invokeAndWait { win.dispose() }
            pages.close()
        }
    }
}
