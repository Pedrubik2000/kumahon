package kumahon.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import chimahon.ocr.OcrLineGeometry
import chimahon.ocr.OcrTextBlock
import chimahon.ocr.withHayaiText
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame

class OcrHitLensTest {
    private val page66 = OcrTextBlock(
        0.114894375f, 0.26932836f, 0.27565446f, 0.50730836f,
        listOf("横領して", "らっしゃいます", "ね?"),
        vertical = true,
        lineGeometries = listOf(
            OcrLineGeometry(0.2295151f, 0.27054423f, 0.27565446f, 0.4052109f, -0.42303467f),
            OcrLineGeometry(0.17352869f, 0.2753084f, 0.21590157f, 0.50730836f, -0.09466553f),
            OcrLineGeometry(0.114894375f, 0.26932836f, 0.15538402f, 0.33799505f, -0.019836426f),
        ),
    ).withHayaiText("横頷してらっしゃいますね?")

    private val page = Rect(0f, 0f, 1530f, 2170f)

    private fun tap(x: Float, y: Float) = hitOcr(listOf(page66), page, Offset(x * page.width, y * page.height))!!

    private fun dictionary(text: String): Int? = listOf("横領", "領して", "横", "頷", "らっしゃいます").firstOrNull { text.startsWith(it) }?.length

    @Test
    fun `tapping the first kanji on page 66 looks up Lens's word`() {
        val hit = tap(0.2526f, 0.287f)
        assertEquals(0, hit.offset)
        assertEquals("横頷してらっしゃいますね", hit.text)
        val better = hit.withLensWord(::dictionary)
        assertEquals("横領してらっしゃいますね?", better.sentence)
        assertEquals("横領してらっしゃいますね", better.text)
        assertEquals(0, better.offset)
        assertEquals(hit.key, better.key)
        assertEquals(listOf("横領して", "らっしゃいます", "ね?"), better.block.lines)
    }

    @Test
    fun `a word both engines read the same is left alone`() {
        val hit = tap(0.1947f, 0.30f)
        assertEquals("らっしゃいますね", hit.text)
        assertSame(hit, hit.withLensWord(::dictionary))
    }

    @Test
    fun `a tie keeps Hayai's word`() {
        val hit = tap(0.2526f, 0.287f)
        assertSame(hit, hit.withLensWord { 1 })
    }

    @Test
    fun `no dictionary answer keeps Hayai's word`() {
        val hit = tap(0.2526f, 0.287f)
        assertSame(hit, hit.withLensWord { null })
    }
}
