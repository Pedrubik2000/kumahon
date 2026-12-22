package chimahon.ocr

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class OverlayBlocksTest {
    private val wide = OcrLineGeometry(.20f, .06f, .95f, .39f)
    private val a = OcrLineGeometry(.48f, .10f, .50f, .22f)
    private val b = OcrLineGeometry(.85f, .10f, .87f, .20f)
    private val dialogue = OcrTextBlock(.48f, .10f, .87f, .22f, listOf("右", "左"), true, listOf(b, a))
    private val zeros = OcrTextBlock(.20f, .06f, .95f, .39f, listOf("0000"))

    @Test
    fun `page 146 oversized line cannot cover two dialogue columns`() {
        listOf(zeros, dialogue).overlayBlocks() shouldBe listOf(dialogue)
        listOf(dialogue, zeros.copy(lineGeometries = listOf(wide))).overlayBlocks() shouldBe listOf(dialogue)
    }

    @Test
    fun `mixed cached block keeps lookup alternatives and tight bounds`() {
        val mixed = zeros.copy(
            lines = listOf("右", "００００", "左"),
            lineGeometries = listOf(b, wide, a),
            vertical = true,
            lensLines = listOf("一", "〇", "二"),
        )
        listOf(mixed).overlayBlocks() shouldBe listOf(dialogue.copy(lensLines = listOf("一", "二")))
        mixed.lines.size shouldBe 3
    }

    @Test
    fun `ordinary numbers and a large heading away from dialogue survive`() {
        val page = listOf(dialogue, zeros.copy(xmax = .25f, ymax = .08f), zeros.copy(ymin = .5f, ymax = .9f, lines = listOf("タイトル")))
        page.overlayBlocks() shouldBe page
    }
}
