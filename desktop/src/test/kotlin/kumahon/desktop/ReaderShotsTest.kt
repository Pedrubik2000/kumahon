package kumahon.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.EncodedImageFormat
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File

private const val GEAR_X = 1920f - 176f

class ReaderShotsTest {
    private val rar = File("C:/dojo/work/kumahon/hanako/v1.rar")
    private val out = System.getProperty("kumahon.shots")?.takeIf { it.isNotBlank() }?.let { File(it) }

    private fun shot(name: String, page: Int, prefs: ReaderPrefs? = null, gear: Boolean = false, view: Int = 1, wheel: Float = 0f) {
        openVolume(rar, File(System.getProperty("java.io.tmpdir"), "kumahon-shots-cache"))!!.use { pages ->
            val scene = ImageComposeScene(1920, 1080, Density(1f)) {
                ReaderView(pages, "hanako", "v1", {}, {}, initialPage = page, prefs = prefs, initialView = view)
            }
            try {
                var image = scene.render(0)
                if (gear) {
                    Thread.sleep(500)
                    scene.render(50_000_000L)
                    scene.sendPointerEvent(PointerEventType.Press, Offset(GEAR_X, 28f))
                    scene.sendPointerEvent(PointerEventType.Release, Offset(GEAR_X, 28f))
                }
                if (wheel != 0f) {
                    Thread.sleep(500)
                    scene.render(50_000_000L)
                    scene.sendPointerEvent(PointerEventType.Scroll, Offset(960f, 540f), scrollDelta = Offset(0f, wheel))
                }
                for (i in 1..40) { Thread.sleep(100); image = scene.render(i * 100_000_000L) }
                val bytes = image.encodeToData(EncodedImageFormat.PNG)!!.bytes
                out?.let { it.mkdirs(); File(it, name).writeBytes(bytes) }
                assertTrue(bytes.size > 20_000)
            } finally { scene.close() }
        }
    }

    @Test fun readerShots(): Unit {
        assumeTrue(rar.isFile)
        shot("pc-reader-slice1-1.png", 0)
        shot("pc-reader-slice1-2.png", 91)
        val prefs = ReaderPrefs(File(System.getProperty("java.io.tmpdir"), "kumahon-shots-reader-${System.nanoTime()}.json"))
        prefs.toggle("hanako", "v1", listOf(58))
        prefs.toggle("hanako", "v1", listOf(120))
        prefs.light(brightness = 70, grey = true)
        shot("pc-reader-p8a-panel.png", 57, prefs, gear = true)
        val scroll = ReaderPrefs(File(System.getProperty("java.io.tmpdir"), "kumahon-shots-scroll-${System.nanoTime()}.json"))
        shot("pc-reader-p8b-scroll.png", 57, scroll, view = SCROLL)
        scroll.fitWidth(true)
        shot("pc-reader-p8b-fitwidth.png", 57, scroll, view = SCROLL)
        shot("pc-reader-p8b-panel.png", 57, scroll, gear = true, view = SCROLL)
        scroll.sharper(true)
        shot("pc-reader-p8c-panel.png", 57, scroll, gear = true)
        scroll.sharper(false)
        scroll.fitWidth(false)
        shot("pc-reader-p8b-wheel.png", 57, scroll, view = SCROLL, wheel = 12f)
    }
}
