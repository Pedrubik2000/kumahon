package eu.kanade.tachiyomi.ui.reader.viewer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OcrTextBlockZoomTest {
    private fun near(a: Float, b: Float) = assertEquals(a, b, 1e-5f)

    @Test
    fun `grows around its centre and keeps its lines in place`() {
        val b = OcrTextBlock(0.4f, 0.4f, 0.6f, 0.5f, listOf("ab", "cd"), true, listOf(OcrLineGeometry(0.5f, 0.4f, 0.6f, 0.5f), OcrLineGeometry(0.4f, 0.4f, 0.5f, 0.5f)))
        val z = b.zoomed(2f)
        near(0.3f, z.xmin); near(0.7f, z.xmax); near(0.35f, z.ymin); near(0.55f, z.ymax)
        val l = z.lineGeometries!!
        near(0.5f, l[0].xmin); near(0.7f, l[0].xmax) // right column stays right of the left one, no overlap
        near(0.3f, l[1].xmin); near(0.5f, l[1].xmax)
    }

    @Test
    fun `pushed back inside the page at an edge`() {
        val z = OcrTextBlock(0.9f, 0f, 1f, 0.1f, listOf("a")).zoomed(2f)
        near(0.8f, z.xmin); near(1f, z.xmax); near(0f, z.ymin); near(0.2f, z.ymax)
    }
}
