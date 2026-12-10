package chimahon.ocr

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class OcrHitTesterTest {

    private val box = OcrNormalizedBounds(0.2f, 0.2f, 0.4f, 0.6f)

    @Test
    fun containsInsideAndOutside() {
        OcrHitTester.contains(box, 0.3f, 0.4f) shouldBe true
        OcrHitTester.contains(box, 0.5f, 0.4f) shouldBe false
        OcrHitTester.contains(box, 0.3f, 0.7f) shouldBe false
    }

    @Test
    fun paddingAndScaleWidenTheBox() {
        OcrHitTester.contains(box, 0.45f, 0.4f) shouldBe false
        OcrHitTester.contains(box, 0.45f, 0.4f, paddingX = 0.06f) shouldBe true
        OcrHitTester.contains(box, 0.45f, 0.4f, scaleX = 2f) shouldBe true
    }

    @Test
    fun findBlockPicksNearestCenterAmongOverlapping() {
        val a = OcrNormalizedBounds(0.1f, 0.1f, 0.5f, 0.5f)
        val b = OcrNormalizedBounds(0.3f, 0.3f, 0.5f, 0.5f)
        OcrHitTester.findBlock(listOf(a, b), 0.4f, 0.4f) { it } shouldBe b
        OcrHitTester.findBlock(listOf(a, b), 0.15f, 0.15f) { it } shouldBe a
    }

    @Test
    fun findBlockOutsideAllIsNull() {
        OcrHitTester.findBlock(listOf(box), 0.9f, 0.9f) { it } shouldBe null
        OcrHitTester.findBlock(emptyList<OcrNormalizedBounds>(), 0.3f, 0.3f) { it } shouldBe null
    }

    @Test
    fun lookupTextStopsAtPunctuation() {
        extractOcrLookupText("食べる。次", 0) shouldBe "食べる"
        extractOcrLookupText("「食べる", 0) shouldBe ""
        extractOcrLookupText("食べる", 99) shouldBe ""
    }
}
