package eu.kanade.tachiyomi.data.ocr

import chimahon.ocr.BoundingBox
import chimahon.ocr.OcrLanguage
import chimahon.ocr.OcrResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OcrEngineTypeTest {

    @Test
    fun `local preference selects local OCR`() {
        assertEquals(OcrEngineType.LOCAL, OcrEngineType.fromPreference("local"))
    }

    @Test
    fun `other preferences select Google Lens`() {
        assertEquals(OcrEngineType.CLOUD, OcrEngineType.fromPreference("cloud"))
        assertEquals(OcrEngineType.CLOUD, OcrEngineType.fromPreference("unexpected"))
    }

    @Test
    fun `Japanese OCR drops boxes without kana or kanji`() {
        val box = BoundingBox(0.0, 0.0, 0.1, 0.1)
        val texts = listOf("12", "!!", "ドドド", "え？", "漢字", "Ｓｃａｎ", "ｶﾀｶﾅ").map { OcrResult(it, box) }
        assertEquals(listOf("ドドド", "え？", "漢字", "ｶﾀｶﾅ"), texts.dropNonJapanese(OcrLanguage.JAPANESE).map { it.text })
        assertEquals(texts, texts.dropNonJapanese(OcrLanguage.ENGLISH))
    }
}
