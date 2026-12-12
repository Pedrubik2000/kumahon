package chimahon.ocr

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PageRecognizerTest {

    private val box = BoundingBox(0.1, 0.2, 0.3, 0.4)

    @Test
    fun `Japanese OCR drops boxes without kana or kanji`() {
        val texts = listOf("12", "!!", "ドドド", "え？", "漢字", "Ｓｃａｎ", "ｶﾀｶﾅ").map { OcrResult(it, box) }
        assertEquals(listOf("ドドド", "え？", "漢字", "ｶﾀｶﾅ"), texts.dropNonJapanese(OcrLanguage.JAPANESE).map { it.text })
        assertEquals(texts, texts.dropNonJapanese(OcrLanguage.ENGLISH))
    }

    @Test
    fun `page blocks retry then filter and shape the blocks`(): Unit = runBlocking {
        var calls = 0
        val engine = PageRecognizer { _, _ ->
            if (++calls == 1) error("lens down")
            listOf(OcrResult("12", box), OcrResult("漢字\nかな", box, forcedOrientation = "vertical"))
        }
        val blocks = engine.pageBlocks(byteArrayOf(1), OcrLanguage.JAPANESE, "ja")
        assertEquals(2, calls)
        assertEquals(1, blocks.size)
        assertEquals(listOf("漢字", "かな"), blocks[0].lines)
        assertEquals(true, blocks[0].vertical)
        assertEquals("ja", blocks[0].language)
    }
}
