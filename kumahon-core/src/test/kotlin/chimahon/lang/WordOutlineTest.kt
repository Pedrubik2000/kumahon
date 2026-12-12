package chimahon.lang

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WordOutlineTest {
    @Test fun redBeatsGreenBeatsBlue() {
        assertEquals("u", WordOutline.pick(listOf("b", "d", "u", "k")))
        assertEquals("d", WordOutline.pick(listOf("b", "d", "k")))
        assertEquals(null, WordOutline.pick(listOf("k")))
    }

    @Test fun rowsLandInTheirBlockOfTheJoinedPage() {
        val texts = listOf("猫が", "犬", "鳥")
        val rows = listOf(Triple(0, 1, "k"), Triple(1, 1, "b"), Triple(3, 1, "u"), Triple(5, 1, "k"))
        assertEquals(listOf("b", "u", null), WordOutline.perText(texts, rows))
    }

    @Test fun furiganaAndTinyBoxesGetNoOutline() {
        assertTrue(WordOutline.skipped("ねこ", 0.1f))
        assertTrue(WordOutline.skipped("猫が好きだ", 0.01f))
        assertFalse(WordOutline.skipped("猫", 0.1f))
    }
}
