package mihon.feature.stats.capture

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReadingMathTest {

    @Test
    fun `active time is capped at the idle timeout`(): Unit {
        assertEquals(5_000L, activeMillis(1_000, 6_000, 120_000))
        assertEquals(120_000L, activeMillis(0, 500_000, 120_000))
        assertEquals(0L, activeMillis(9_000, 8_000, 120_000))
    }

    @Test
    fun `a gap past the timeout is idle`(): Unit {
        assertTrue(isIdleGap(0, 120_001, 120_000))
        assertFalse(isIdleGap(0, 120_000, 120_000))
    }

    @Test
    fun `characters skip whitespace and count distinct code points`(): Unit {
        assertEquals(6L to 4L, pageCharacters("あい あい\nうえ"))
        assertEquals(0L to 0L, pageCharacters("  \n"))
        assertEquals(2L to 2L, pageCharacters("\uD83D\uDE00あ"))
    }

    @Test
    fun `hash falls back to the locator without text`(): Unit {
        assertEquals(pageTextHash("", "1:2"), pageTextHash("  ", "1:2"))
        assertNotEquals(pageTextHash("", "1:2"), pageTextHash("", "1:3"))
        assertEquals(40, pageTextHash("あ", "1:2").length)
    }

    @Test
    fun `page unit id is stable and a canonical uuid`(): Unit {
        val a = pageUnitUuid("t", "1:2")
        assertEquals(a, pageUnitUuid("t", "1:2"))
        assertNotEquals(a, pageUnitUuid("t", "1:3"))
        assertEquals(a, java.util.UUID.fromString(a).toString())
    }
}
