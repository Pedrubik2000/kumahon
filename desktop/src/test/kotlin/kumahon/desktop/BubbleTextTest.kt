package kumahon.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.EncodedImageFormat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class BubbleTextTest {
    @Test fun wordsTakeTheirColoursAndRowsPastTheEndAreCut() {
        val t = bubbleText("妖精さんがいる", listOf(Triple(0, 4, "u"), Triple(5, 2, "d"), Triple(6, 9, "b"), Triple(1, 1, "k")))
        assertEquals("妖精さんがいる", t.text)
        val spans = t.spanStyles.map { Triple(it.start, it.end, it.item.color) }
        assertEquals(listOf(Triple(0, 4, K.red), Triple(5, 7, K.green), Triple(6, 7, K.blue)), spans)
    }

    @Test fun noRowsIsPlainText() {
        assertEquals(0, bubbleText("abc", emptyList()).spanStyles.size)
    }

    @Test fun panelShot(@TempDir dir: File): Unit = FakeKumapie(dir) { _, _ -> 200 to """{"rows":[[0,4,"u"],[5,2,"d"],[8,3,"b"]]}""" }.use { k ->
        val scene = ImageComposeScene(1280, 800, Density(1f)) {
            Box(Modifier.fillMaxSize().background(Look.page)) {
                BubblePanel("妖精さんがいる。学校の七不思議", k.cards, Modifier.align(Alignment.BottomCenter).padding(24.dp))
            }
        }
        try {
            var image = scene.render(0)
            for (i in 1..10) { Thread.sleep(50); image = scene.render(i * 100_000_000L) }
            File("C:/dojo/work/kumahon-desktop/shots").apply { mkdirs() }.resolve("bubble-panel.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        } finally { scene.close() }
    }
}
