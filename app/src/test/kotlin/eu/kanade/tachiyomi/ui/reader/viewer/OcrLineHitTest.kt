package eu.kanade.tachiyomi.ui.reader.viewer

import chimahon.ocr.OcrCharacterLine
import chimahon.ocr.OcrHitTester
import chimahon.ocr.OcrNormalizedBounds
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class OcrLineHitTest {

    // Two vertical columns, read right (offset 0..3) then left (offset 4..7).
    private val columns = listOf(
        OcrCharacterLine(Unit, "ABCD", 0, left = 60f, top = 0f, right = 70f, bottom = 100f, rotation = 0f, vertical = true),
        OcrCharacterLine(Unit, "EFGH", 4, left = 40f, top = 0f, right = 50f, bottom = 100f, rotation = 0f, vertical = true),
    )

    @Test
    fun `tap between columns snaps to the nearest column and character`() {
        // x=57 is 3 from the right column, 7 from the left; y=60 is the third cell (C).
        val hit = OcrHitTester.hitLines(columns, 57f, 60f, snapDistance = Float.POSITIVE_INFINITY)
        assertEquals(2, hit?.textOffset)
        // Without snapping (the novel viewer's page-wide hit test) a gap still gives nothing.
        assertNull(OcrHitTester.hitLines(columns, 57f, 60f))
    }

    @Test
    fun `tap far from any line or block gives nothing`() {
        assertNull(OcrHitTester.hitLines(columns, 200f, 60f, snapDistance = 5f))
        val block = OcrNormalizedBounds(0.4f, 0f, 0.7f, 1f)
        assertNull(OcrHitTester.findBlock(listOf(block), 0.95f, 0.5f) { it })
    }

    @Test
    fun `vertical lines of one column read top to bottom before the next column`() {
        // A and B are the top and bottom halves of the right column; B sits a hair further right.
        val block = OcrTextBlock(
            xmin = 0.55f, ymin = 0.1f, xmax = 0.86f, ymax = 0.6f,
            lines = listOf("A", "B", "C"),
            vertical = true,
            lineGeometries = listOf(
                OcrLineGeometry(0.75f, 0.10f, 0.85f, 0.30f),
                OcrLineGeometry(0.76f, 0.35f, 0.86f, 0.60f),
                OcrLineGeometry(0.55f, 0.10f, 0.65f, 0.50f),
            ),
        )
        assertEquals("ABC", block.orderedFullText)
        assertEquals(1, block.toOrderedOffset(1))
    }

    @Test
    fun `an empty line Lens added does not move the popup's offset`() {
        val block = OcrTextBlock(
            xmin = 0.51f, ymin = 0.37f, xmax = 0.61f, ymax = 0.48f,
            lines = listOf("", "出落ち芸と", "理不尽芸の", "完璧な融合かと…"),
            vertical = true,
            lineGeometries = listOf(
                OcrLineGeometry(0.5781f, 0.3753f, 0.6007f, 0.4320f, 0.07f),
                OcrLineGeometry(0.5713f, 0.3740f, 0.5901f, 0.4380f, 0.37f),
                OcrLineGeometry(0.5453f, 0.3747f, 0.5650f, 0.4400f, -0.07f),
                OcrLineGeometry(0.5180f, 0.3747f, 0.5368f, 0.4773f, -0.05f),
            ),
        )
        val sentence = block.orderedDisplayText
        assertEquals("出落ち芸と理不尽芸の完璧な融合かと…", sentence)
        assertEquals(0, block.toOrderedOffset(0))
        assertEquals("理", sentence[block.toOrderedOffset(5)].toString())
        assertEquals(sentence.length, block.toOrderedOffset(block.fullText.length))
    }

    @Test
    fun `a horizontal box gives the popup the tapped word, past the spaces between its lines`() {
        val block = OcrTextBlock(
            xmin = 0.6667f, ymin = 0.5220f, xmax = 0.8230f, ymax = 0.5654f,
            lines = listOf("忙しそうだから", "話しかけられずに", "二時間経過したこまろ", "!", ""),
            vertical = false,
            lineGeometries = listOf(
                OcrLineGeometry(0.6676f, 0.5220f, 0.7853f, 0.5340f, 0.02f),
                OcrLineGeometry(0.6695f, 0.5361f, 0.8022f, 0.5494f, 0.08f),
                OcrLineGeometry(0.6667f, 0.5514f, 0.8230f, 0.5654f, 0.08f),
                OcrLineGeometry(0.6723f, 0.5520f, 0.6855f, 0.5633f, -0.14f),
                OcrLineGeometry(0.7052f, 0.5587f, 0.7194f, 0.5647f, 90.2f),
            ),
        )
        val sentence = block.orderedDisplayText
        assertEquals("忙しそうだから 話しかけられずに 二時間経過したこまろ ! ", sentence)
        val tapped = block.fullText.indexOf("経過")
        assertEquals("経過", sentence.substring(block.toOrderedOffset(tapped)).take(2))
        assertEquals("忙", sentence[block.toOrderedOffset(0)].toString())
        assertEquals("話", sentence[block.toOrderedOffset(7)].toString())
        assertEquals("!", sentence[block.toOrderedOffset(block.fullText.length - 1)].toString())
        assertEquals(sentence.length, block.toOrderedOffset(block.fullText.length))

        val shown = block.displayText
        assertEquals(sentence, shown)
        assertEquals("経過", shown.substring(block.toDisplayOffset(tapped)).take(2))
    }

    @Test
    fun `the screen lookup popup gets the tapped word when the lines are not in reading order`() {
        val block = OcrTextBlock(
            xmin = 0.1f, ymin = 0.1f, xmax = 0.5f, ymax = 0.2f,
            lines = listOf("二時間経過した", "話しかけられずに"),
            vertical = false,
            lineGeometries = listOf(
                OcrLineGeometry(0.1f, 0.15f, 0.5f, 0.2f),
                OcrLineGeometry(0.1f, 0.10f, 0.5f, 0.15f),
            ),
        )
        assertEquals("二時間経過した 話しかけられずに", block.displayText)
        assertEquals("話しかけられずに 二時間経過した", block.orderedDisplayText)
        val tapped = block.fullText.indexOf("話")
        assertEquals("話", block.displayText[block.toDisplayOffset(tapped)].toString())
        assertEquals("話", block.orderedDisplayText[block.toOrderedOffset(tapped)].toString())
        assertEquals("経", block.orderedDisplayText[block.toOrderedOffset(3)].toString())
        assertEquals(block.displayText.length, block.toDisplayOffset(block.fullText.length))
    }
}
