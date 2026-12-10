package chimahon.ocr

import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class LensMergerTest {

    private fun geo(cx: Float, cy: Float, w: Float, h: Float) = GeometryData(cx, cy, w, h, 0f, 0f)

    private fun lensLine(text: String, cx: Float, cy: Float, w: Float, h: Float) =
        Line(text, emptyList(), geo(cx, cy, w, h))

    private fun result(vararg lines: Line) =
        LensResult(lines.joinToString("") { it.text }, listOf(Paragraph("", lines.toList(), null)), null)

    private fun box(text: String, x: Double, y: Double, w: Double, h: Double) =
        OcrResult(text, BoundingBox(x, y, w, h))

    private val config = MergeConfig(language = OcrLanguage.JAPANESE)

    @Test
    fun flattenEmptyResult() {
        LensMerger.flattenToPixelLines(LensResult("", emptyList(), null), 1000, 1500, OcrLanguage.JAPANESE) shouldBe emptyList()
    }

    @Test
    fun flattenSkipsLinesWithoutGeometryAndBlankText() {
        val r = result(
            Line("あ", emptyList(), null),
            lensLine("   ", 0.5f, 0.5f, 0.1f, 0.1f),
            lensLine("い う", 0.5f, 0.5f, 0.1f, 0.1f),
        )
        val out = LensMerger.flattenToPixelLines(r, 1000, 1500, OcrLanguage.JAPANESE)
        out shouldHaveSize 1
        out[0].text shouldBe "いう"
    }

    @Test
    fun flattenScalesToPixels() {
        val out = LensMerger.flattenToPixelLines(result(lensLine("あ", 0.5f, 0.5f, 0.1f, 0.2f)), 1000, 1500, OcrLanguage.JAPANESE)
        out shouldHaveSize 1
        out[0].tightBoundingBox.x shouldBe (450.0 plusOrMinus 0.01)
        out[0].tightBoundingBox.y shouldBe (600.0 plusOrMinus 0.01)
        out[0].tightBoundingBox.width shouldBe (100.0 plusOrMinus 0.01)
        out[0].tightBoundingBox.height shouldBe (300.0 plusOrMinus 0.01)
    }

    @Test
    fun autoMergeEmpty() {
        LensMerger.autoMerge(emptyList(), 1000, 1500, config) shouldBe emptyList()
    }

    @Test
    fun autoMergeSingle() {
        val out = LensMerger.autoMerge(listOf(box("あいう", 500.0, 100.0, 50.0, 200.0)), 1000, 1500, config)
        out shouldHaveSize 1
        out[0].text shouldBe "あいう"
    }

    @Test
    fun autoMergeAdjacentColumns() {
        val out = LensMerger.autoMerge(
            listOf(box("だから", 400.0, 100.0, 50.0, 150.0), box("おまえは", 470.0, 100.0, 50.0, 180.0)),
            1000, 1500, config,
        )
        out shouldHaveSize 1
        out[0].text shouldBe "おまえは\nだから"
        out[0].isMerged shouldBe true
        out[0].tightBoundingBox shouldBe BoundingBox(400.0, 100.0, 120.0, 180.0)
    }

    @Test
    fun autoMergeFarApart() {
        val out = LensMerger.autoMerge(
            listOf(box("だから", 100.0, 100.0, 50.0, 150.0), box("おまえは", 800.0, 900.0, 50.0, 180.0)),
            1000, 1500, config,
        )
        out.map { it.text } shouldBe listOf("だから", "おまえは")
    }

    @Test
    fun autoMergeDisabledKeepsLines() {
        val lines = listOf(box("だから", 400.0, 100.0, 50.0, 150.0), box("おまえは", 470.0, 100.0, 50.0, 180.0))
        val out = LensMerger.autoMerge(lines, 1000, 1500, config.copy(enabled = false))
        out shouldBe lines
    }
}

