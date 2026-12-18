package chimahon.ocr

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class DoubledKanjiTest {
    private val tablet = OcrTextBlock(
        0.700f, 0.553f, 0.836f, 0.621f,
        listOf("", "穏便に", "済まない", "でしょ。"),
        vertical = true,
        lineGeometries = listOf(
            OcrLineGeometry(0.811f, 0.553f, 0.836f, 0.591f, 0f),
            OcrLineGeometry(0.770f, 0.557f, 0.795f, 0.605f, 0f),
            OcrLineGeometry(0.732f, 0.555f, 0.757f, 0.621f, 0f),
            OcrLineGeometry(0.700f, 0.553f, 0.726f, 0.613f, 0f),
        ),
    )

    private val raw = OcrTextBlock(
        0.69987595f, 0.5540034f, 0.83629364f, 0.62134147f,
        listOf("ま便か", "穏便に", "済まない", "でしょ。"),
        vertical = true,
        lineGeometries = listOf(
            OcrLineGeometry(0.7408057f, 0.57402945f, 0.83629364f, 0.5906961f, 0.055663213f),
            OcrLineGeometry(0.7701888f, 0.5573356f, 0.7953725f, 0.604669f, 0.016235352f),
            OcrLineGeometry(0.731319f, 0.55467474f, 0.7554533f, 0.62134147f, 0.060668927f),
            OcrLineGeometry(0.69987595f, 0.5540034f, 0.7261089f, 0.61333674f, 0.023406982f),
        ),
    )

    private fun line(text: String) = OcrTextBlock(0.1f, 0.1f, 0.5f, 0.15f, listOf(text))

    private fun columns(vararg text: String) = OcrTextBlock(
        0.1f, 0.1f, 0.2f, 0.4f,
        text.toList(),
        vertical = true,
        lineGeometries = text.indices.map { OcrLineGeometry(0.2f - 0.04f * (it + 1), 0.1f, 0.2f - 0.04f * it, 0.4f, 0f) },
    )

    @Test
    fun `a kanji Hayai has twice where Lens read it once is kept once`() {
        val read = tablet.withHayaiText("てか穏穏便に済まないでしょ。")
        read.lines shouldBe listOf("てか", "穏便に", "済まない", "でしょ。")
        read.lensLines shouldBe listOf("", "穏便に", "済まない", "でしょ。")
        raw.withHayaiText("てか穏穏便に済まないでしょ。").lines shouldBe listOf("てか", "穏便に", "済まない", "でしょ。")
    }

    @Test
    fun `Hayai's right reading is unchanged`() {
        tablet.withHayaiText("てか穏便に済まないでしょ。").lines shouldBe listOf("てか", "穏便に", "済まない", "でしょ。")
    }

    @Test
    fun `a block of one line gets the same rule`() {
        line("穏便に").withHayaiText("穏穏便に").lines shouldBe listOf("穏便に")
    }

    @Test
    fun `a repeat Lens also saw is kept`() {
        columns("日日の", "ことだ").withHayaiText("日日のことだ").lines shouldBe listOf("日日の", "ことだ")
        line("人人人").withHayaiText("人人人").lines shouldBe listOf("人人人")
    }

    @Test
    fun `a kanji Lens did not read at that place is kept twice`() {
        columns("便に", "済まない").withHayaiText("穏穏便に済まない").lines shouldBe listOf("穏穏便に", "済まない")
    }

    @Test
    fun `kana, marks and the repeat sign are left as Hayai gives them`() {
        line("どうして!").withHayaiText("どうしてて!!").lines shouldBe listOf("どうしてて!!")
        columns("ああ", "そう…").withHayaiText("あああそう……").lines shouldBe listOf("あああ", "そう……")
        line("時々").withHayaiText("時々々").lines shouldBe listOf("時々々")
        line("ハハ").withHayaiText("ハハハ").lines shouldBe listOf("ハハハ")
    }
}
