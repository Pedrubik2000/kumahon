package chimahon.ocr

import io.kotest.matchers.shouldBe
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class LensReadingTest {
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

    private val page67 = OcrTextBlock(
        0.77152544f, 0.105252154f, 0.8195481f, 0.2065855f,
        listOf("横領!"),
        vertical = true,
        lineGeometries = listOf(OcrLineGeometry(0.77152544f, 0.105252154f, 0.8195481f, 0.2065855f, -0.2716675f)),
    ).withHayaiText("横領!?")

    private fun matchLength(text: String): Int? = when {
        text.startsWith("横領") -> 2
        text.startsWith("領して") -> 3
        text.startsWith("横") || text.startsWith("頷") -> 1
        else -> null
    }

    @Test
    fun `page 66 keeps Lens's lines beside Hayai's`() {
        page66.lines shouldBe listOf("横頷して", "らっしゃいます", "ね?")
        page66.lensLines shouldBe listOf("横領して", "らっしゃいます", "ね?")
    }

    @Test
    fun `page 66 offers Lens's text only where the tapped word differs`() {
        page66.lensLookupText(0) shouldBe "横領してらっしゃいますね"
        page66.lensLookupText(1) shouldBe "領してらっしゃいますね"
        page66.lensLookupText(2) shouldBe null
        page66.lensLookupText(4) shouldBe null
    }

    @Test
    fun `page 66 takes Lens's word when its match is longer`() {
        val lens = page66.lensLookupText(0)!!
        lensWordWins(matchLength("横頷してらっしゃいますね"), matchLength(lens)) shouldBe true
        val better = page66.withLensWord(0, matchLength(lens)!!)
        better.lines shouldBe listOf("横領して", "らっしゃいます", "ね?")
        better.lineGeometries shouldBe page66.lineGeometries
        better.lensLookupText(0) shouldBe null
    }

    @Test
    fun `only the matched characters change`() {
        val block = OcrTextBlock(0f, 0f, 1f, 1f, listOf("熟帯魚の領", "餌"), vertical = true).withHayaiText("熱帯魚の頷餌")
        block.lines shouldBe listOf("熱帯魚の頷", "餌")
        block.withLensWord(4, 1).lines shouldBe listOf("熱帯魚の領", "餌")
        block.withLensWord(0, 3).lines shouldBe listOf("熟帯魚の頷", "餌")
    }

    @Test
    fun `a tie or a shorter Lens match keeps Hayai's word`() {
        lensWordWins(2, 2) shouldBe false
        lensWordWins(3, 2) shouldBe false
        lensWordWins(null, null) shouldBe false
        lensWordWins(null, 1) shouldBe true
    }

    @Test
    fun `page 67 has no alternative when the lines differ in length`() {
        page67.lines shouldBe listOf("横領!?")
        page67.lensLines shouldBe listOf("横領!")
        page67.lensAlternative() shouldBe null
        page67.lensLookupText(0) shouldBe null
        page67.withLensWord(0, 2) shouldBe page67
    }

    @Test
    fun `the same text from both engines stores no Lens lines`() {
        OcrTextBlock(0f, 0f, 1f, 1f, listOf("横領", "して"), vertical = true).withHayaiText("横領して").lensLines shouldBe null
    }

    @Test
    fun `a word across two columns in reading order takes Lens's characters in both`() {
        val col = { x: Float -> OcrLineGeometry(x, 0.1f, x + 0.04f, 0.5f) }
        val block = OcrTextBlock(
            0.5f, 0.1f, 0.7f, 0.6f, listOf("頷する", "これは横"), vertical = true,
            lineGeometries = listOf(col(0.5f), col(0.6f)), lensLines = listOf("領する", "これは横"),
        )
        val order = block.orderedLineIndices()
        order shouldBe listOf(1, 0)
        block.lensLookupText(3, order) shouldBe "横領する"
        block.withLensWord(3, 2, order).lines shouldBe listOf("領する", "これは横")
    }

    @Test
    fun `a page saved before this change loads, and Lens's lines survive a save`() {
        val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
        val old = """{"xmin":0.1,"ymin":0.2,"xmax":0.3,"ymax":0.4,"lines":["横頷して"],"vertical":true}"""
        json.decodeFromString<OcrTextBlock>(old).lensLines shouldBe null
        json.decodeFromString<OcrTextBlock>(old).lensLookupText(0) shouldBe null
        json.decodeFromString<OcrTextBlock>(json.encodeToString(page66)) shouldBe page66
        json.encodeToString(page67.copy(lensLines = null)).contains("lensLines") shouldBe false
    }
}
