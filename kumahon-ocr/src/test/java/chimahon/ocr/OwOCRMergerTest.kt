package chimahon.ocr

import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class OwOCRMergerTest {

    private fun col(text: String, left: Double, top: Double, right: Double, bottom: Double) =
        EngineLine(text, NormalizedBBox(left, top, right, bottom), WritingDirection.TTB, OcrLanguage.JAPANESE)

    private val config = MergeConfig(language = OcrLanguage.JAPANESE, imageWidth = 1000.0, imageHeight = 1500.0)

    @Test
    fun emptyInputGivesNothing() {
        OwOCRMerger.merge(emptyList(), config) shouldBe emptyList()
    }

    @Test
    fun disabledConfigGivesNothing() {
        OwOCRMerger.merge(listOf(col("こんにちは", 0.5, 0.1, 0.55, 0.3)), config.copy(enabled = false)) shouldBe emptyList()
    }

    @Test
    fun singleLineStaysOneBlock() {
        val r = OwOCRMerger.merge(listOf(col("こんにちは", 0.5, 0.1, 0.55, 0.3)), config)
        r shouldHaveSize 1
        r[0].text shouldBe "こんにちは"
    }

    @Test
    fun adjacentVerticalColumnsMergeRightToLeft() {
        val r = OwOCRMerger.merge(
            listOf(
                col("だから", 0.40, 0.10, 0.45, 0.25),
                col("おまえは", 0.47, 0.10, 0.52, 0.28),
            ),
            config,
        )
        r shouldHaveSize 1
        r[0].text shouldBe "おまえは\nだから"
        r[0].isMerged shouldBe true
    }

    @Test
    fun farApartColumnsStaySeparate() {
        val r = OwOCRMerger.merge(
            listOf(
                col("だから", 0.10, 0.10, 0.15, 0.25),
                col("おまえは", 0.80, 0.60, 0.85, 0.78),
            ),
            config,
        )
        r.map { it.text } shouldBe listOf("だから", "おまえは")
    }

    @Test
    fun inputOrderDoesNotChangeResult() {
        val a = col("だから", 0.40, 0.10, 0.45, 0.25)
        val b = col("おまえは", 0.47, 0.10, 0.52, 0.28)
        OwOCRMerger.merge(listOf(a, b), config) shouldBe OwOCRMerger.merge(listOf(b, a), config)
    }

    @Test
    fun identicalDuplicateLinesAreHandled() {
        val a = col("だから", 0.40, 0.10, 0.45, 0.25)
        val r = OwOCRMerger.merge(listOf(a, a), config)
        r shouldHaveSize 1
        r[0].text shouldBe "だから\nだから"
    }
}

