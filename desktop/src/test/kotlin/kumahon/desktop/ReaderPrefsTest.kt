package kumahon.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ReaderPrefsTest {
    @TempDir lateinit var dir: File

    @Test fun fitWidthSurvivesARestart() {
        val f = File(dir, "reader.json")
        ReaderPrefs(f).fitWidth(true)
        assertEquals(true, ReaderPrefs(f).fitWidth)
        ReaderPrefs(f).fitWidth(false)
        assertEquals(false, ReaderPrefs(f).fitWidth)
        ReaderPrefs(f).sharper(true)
        assertEquals(true, ReaderPrefs(f).sharper)
        assertEquals(File(dir, "sharper").absolutePath, ReaderPrefs(f).sharperDir.absolutePath)
    }

    @Test fun bookmarksAndLightSurviveARestart() {
        val f = File(dir, "reader.json")
        ReaderPrefs(f).apply {
            toggle("hanako", "v1", listOf(11, 10))
            toggle("hanako", "v1", listOf(40))
            light(brightness = 60, invert = true)
        }
        val again = ReaderPrefs(f)
        assertEquals(setOf(10, 40), again.bookmarks("hanako", "v1"))
        assertEquals(emptySet<Int>(), again.bookmarks("hanako", "v2"))
        assertEquals(60, again.brightness)
        again.toggle("hanako", "v1", listOf(10, 11))
        assertEquals(setOf(40), ReaderPrefs(f).bookmarks("hanako", "v1"))
    }

    @Test fun lightFilterDimsAfterInverting() {
        assertNull(lightFilter(100, grey = false, invert = false))
        assertEquals(0xFF000000.toInt(), pixel(Color.White, lightFilter(50, grey = false, invert = true)))
        val dimGrey = pixel(Color.Red, lightFilter(50, grey = true, invert = false))
        val r = dimGrey shr 16 and 255
        assertEquals(r, dimGrey shr 8 and 255)
        assertEquals(true, r in 20..60)
    }

    private fun pixel(c: Color, filter: androidx.compose.ui.graphics.ColorFilter?): Int {
        val src = ImageBitmap(4, 4)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(src), androidx.compose.ui.geometry.Size(4f, 4f)) { drawRect(c) }
        val scene = ImageComposeScene(4, 4, Density(1f)) { Image(src, null, Modifier.fillMaxSize(), colorFilter = filter) }
        val shot = scene.render()
        scene.close()
        return shot.toComposeImageBitmap().let { b -> IntArray(1).also { b.readPixels(it, 1, 1, 1, 1) }[0] }
    }
}
