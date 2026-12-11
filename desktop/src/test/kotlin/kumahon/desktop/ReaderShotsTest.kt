package kumahon.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.EncodedImageFormat
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File

class ReaderShotsTest {
    private val rar = File("C:/dojo/work/kumahon/hanako/v1.rar")
    private val out = File("C:/dojo/state/oficina/files/ramon")

    private fun shot(name: String, page: Int) {
        openVolume(rar)!!.use { pages ->
            val scene = ImageComposeScene(1920, 1080, Density(1f)) {
                ReaderView(pages, "hanako", "v1", {}, {}, initialPage = page)
            }
            try {
                var image = scene.render(0)
                for (i in 1..40) { Thread.sleep(100); image = scene.render(i * 100_000_000L) }
                val bytes = image.encodeToData(EncodedImageFormat.PNG)!!.bytes
                out.mkdirs()
                File(out, name).writeBytes(bytes)
                assertTrue(bytes.size > 20_000)
            } finally { scene.close() }
        }
    }

    @Test fun readerShots(): Unit {
        assumeTrue(rar.isFile)
        shot("pc-reader-slice1-1.png", 0)
        shot("pc-reader-slice1-2.png", 91)
    }
}
