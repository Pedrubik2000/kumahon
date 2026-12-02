package chimahon.srs

import chimahon.srs.Places.BookRow
import chimahon.srs.Places.ReadRow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class PlacesTest {
    private val ms = 1_700_000_000_000L

    @Test fun `anilist id wins over title`() {
        val m = Places.read(listOf(ReadRow("Frieren", 154587, 3.0, 12, ms)))
        assertEquals(setOf("al:154587"), m.keys)
        assertEquals(3.0, m.getValue("al:154587").getDouble("vol"), 0.0)
        assertEquals(12, m.getValue("al:154587").getInt("page"))
        assertFalse(m.getValue("al:154587").has("pages"))
    }

    @Test fun `title only key is normalised`() {
        val m = Places.read(listOf(ReadRow("Sousou no Frieren, Vol. 3", null, 3.0, 1, ms)))
        assertEquals(setOf("t:sousounofrieren"), m.keys)
    }

    @Test fun `null key and never read are skipped`() {
        val m = Places.read(listOf(ReadRow("!!!", null, 1.0, 1, ms), ReadRow("A", null, 1.0, 1, 0)))
        assertEquals(emptyMap<String, Any>(), m)
    }

    @Test fun `a chapter without a number is no place`() {
        assertEquals(emptyMap<String, Any>(), Places.read(listOf(ReadRow("Special", 7L, -1.0, 3, 1_700_000_000_000L))))
    }

    @Test fun `seconds become ms and the newest volume is chosen`() {
        val m = Places.read(
            listOf(
                ReadRow("X", 1, 5.0, 9, 1_700_000_000L), // seconds, older than the next
                ReadRow("X", 1, 2.0, 4, ms + 5_000),
                ReadRow("X", 1, 1.0, 1, ms - 5_000),
            ),
        )
        assertEquals(2.0, m.getValue("al:1").getDouble("vol"), 0.0)
        assertEquals(ms + 5_000, m.getValue("al:1").getLong("at"))
        assertEquals(ms, Places.read(listOf(ReadRow("X", 1, 5.0, 9, 1_700_000_000L))).getValue("al:1").getLong("at"))
    }

    @Test fun `books map position, length and key`() {
        val m = Places.books(listOf(BookRow("Book (light novel)", 1234, 50000, ms), BookRow("Zero", 0, 10, ms), BookRow("Unseen", 5, 10, 0), BookRow("??", 5, 10, ms)))
        assertEquals(setOf("t:book"), m.keys)
        assertEquals(1234L, m.getValue("t:book").getLong("pos"))
        assertEquals(50000L, m.getValue("t:book").getLong("len"))
    }
}
