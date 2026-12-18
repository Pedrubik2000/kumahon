package chimahon.ocr

import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class CrossLineTest {
    private val strip = OcrLineGeometry(0.7408057f, 0.57402945f, 0.83629364f, 0.5906961f, 0.055663213f)
    private val second = OcrLineGeometry(0.7701888f, 0.5573356f, 0.7953725f, 0.604669f, 0.016235352f)
    private val third = OcrLineGeometry(0.731319f, 0.55467474f, 0.7554533f, 0.62134147f, 0.060668927f)
    private val fourth = OcrLineGeometry(0.69987595f, 0.5540034f, 0.7261089f, 0.61333674f, 0.023406982f)

    private val bubble = OcrTextBlock(
        0.69987595f, 0.5540034f, 0.83629364f, 0.62134147f,
        listOf("ま便か", "穏便に", "済まない", "でしょ。"),
        vertical = true,
        lineGeometries = listOf(strip, second, third, fourth),
    )

    private val neighbour = OcrTextBlock(
        0.063417554f, 0.81179214f, 0.23187721f, 0.9599483f,
        listOf("明後日のさま", "ゼーリエ様の", "現地入りまで", "波風は少ないほうが", "いいでしょ。"),
        vertical = true,
        lineGeometries = listOf(
            OcrLineGeometry(0.20144698f, 0.81867003f, 0.23187721f, 0.8986701f, 0.02007313f),
            OcrLineGeometry(0.1752426f, 0.8139993f, 0.20252487f, 0.91466594f, -0.004699707f),
            OcrLineGeometry(0.13566698f, 0.8132955f, 0.16609721f, 0.9132955f, -0.22210692f),
            OcrLineGeometry(0.09613539f, 0.81328166f, 0.12446697f, 0.9599483f, -0.3215027f),
            OcrLineGeometry(0.063417554f, 0.81179214f, 0.09279846f, 0.9024588f, -1.2134703f),
        ),
    )

    private fun OcrTextBlock.read() = orderedLineIndices().map { lines[it] }

    @Test
    fun `a line lying across the columns is dropped and its free end becomes an empty column`() {
        val clean = bubble.withoutCrossLines()
        clean.lines shouldBe listOf("", "穏便に", "済まない", "でしょ。")
        val column = clean.lineGeometries!!.first()
        column.xmax shouldBe strip.xmax
        column.xmin shouldBe (second.xmax plusOrMinus 0.02f)
        column.ymin shouldBe fourth.ymin
        column.ymax shouldBe strip.ymax
        clean.lineGeometries.drop(1) shouldBe listOf(second, third, fourth)
        clean.withoutCrossLines() shouldBe clean
    }

    @Test
    fun `Hayai's text goes into the real columns in reading order`() {
        val read = bubble.withHayaiText("てか穏便に済まないでしょ。")
        read.read() shouldBe listOf("てか", "穏便に", "済まない", "でしょ。")
        read.lines shouldBe listOf("てか", "穏便に", "済まない", "でしょ。")
        read.lensLines shouldBe listOf("", "穏便に", "済まない", "でしょ。")
        read.lensAlternative() shouldBe null
    }

    @Test
    fun `without free space the text no column claims joins the first column`() {
        val tight = bubble.copy(lineGeometries = listOf(strip.copy(xmax = second.xmax), second, third, fourth))
        tight.withoutCrossLines().lines shouldBe listOf("穏便に", "済まない", "でしょ。")
        tight.withHayaiText("てか穏便に済まないでしょ。").read() shouldBe listOf("てか穏便に", "済まない", "でしょ。")
    }

    @Test
    fun `a horizontal block drops a line standing across its rows`() {
        fun turned(g: OcrLineGeometry) = OcrLineGeometry(g.ymin, g.xmin, g.ymax, g.xmax)
        val rows = OcrTextBlock(
            bubble.ymin, bubble.xmin, bubble.ymax, bubble.xmax,
            bubble.lines,
            vertical = false,
            lineGeometries = bubble.lineGeometries!!.map(::turned),
        )
        rows.withoutCrossLines().lines shouldBe listOf("", "穏便に", "済まない", "でしょ。")
    }

    @Test
    fun `a block with no cross line is left alone`() {
        neighbour.withoutCrossLines() shouldBe neighbour
        neighbour.withHayaiText("明後日のゼーリエ様の現地入りまで波風は少ないほうがいいでしょ。").lines shouldBe
            listOf("明後日の", "ゼーリエ様の", "現地入りまで", "波風は少ないほうが", "いいでしょ。")
        bubble.copy(lines = bubble.lines.take(2), lineGeometries = listOf(strip, second)).withoutCrossLines().lines shouldBe listOf("ま便か", "穏便に")
    }
}
