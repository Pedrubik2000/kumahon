package chimahon.ocr

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class OcrBlocksTest {

    private fun result(text: String, box: BoundingBox, orientation: String? = null, parts: List<BoundingBox>? = null) =
        OcrResult(text, box, forcedOrientation = orientation, constituentBoxes = parts)

    @Test
    fun mapsBoxTextOrientationAndLines() {
        val parts = listOf(BoundingBox(0.1, 0.2, 0.1, 0.3, rotation = 2.0), BoundingBox(0.3, 0.2, 0.1, 0.3))
        val blocks = listOf(result("ab\n \ncd", BoundingBox(0.1, 0.2, 0.3, 0.3), "vertical", parts)).toTextBlocks("ja")
        blocks.size shouldBe 1
        val b = blocks[0]
        b.xmin shouldBe 0.1f
        b.ymin shouldBe 0.2f
        b.xmax shouldBe 0.4f
        b.ymax shouldBe 0.5f
        b.lines shouldBe listOf("ab", "cd")
        b.vertical shouldBe true
        b.language shouldBe "ja"
        b.lineGeometries!![0] shouldBe OcrLineGeometry(0.1f, 0.2f, 0.2f, 0.5f, 2f)
        b.lineGeometries!![1].rotation shouldBe 0f
    }

    @Test
    fun clampsToThePageAndDropsEmptyBoxes() {
        val blocks = listOf(
            result("a", BoundingBox(-0.2, 0.9, 1.5, 0.5)),
            result("b", BoundingBox(1.2, 0.1, 0.1, 0.1)),
            result("c", BoundingBox(0.1, 0.1, 0.0, 0.2)),
        ).toTextBlocks()
        blocks.size shouldBe 1
        blocks[0].xmin shouldBe 0f
        blocks[0].xmax shouldBe 1f
        blocks[0].ymax shouldBe 1f
        blocks[0].vertical shouldBe false
        blocks[0].language shouldBe ""
        blocks[0].lineGeometries shouldBe null
    }
}
