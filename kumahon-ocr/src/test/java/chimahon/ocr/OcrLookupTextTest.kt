package chimahon.ocr

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class OcrLookupTextTest {

    @Test
    fun lookupTextStopsAtPunctuation() {
        extractOcrLookupText("食べる。次", 0) shouldBe "食べる"
        extractOcrLookupText("「食べる", 0) shouldBe ""
        extractOcrLookupText("食べる", 99) shouldBe ""
    }
}
