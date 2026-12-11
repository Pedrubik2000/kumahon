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

    private fun place(vol: Double, page: Int, pages: Int?, at: Long) = kumahub.srs.SyncProtocol.readPlace(vol, page, pages, at)

    @Test fun `a newer hub place is applied`() {
        assertEquals(40, Places.fromHub(place(1.0, 40, null, ms + 5000), 1.0, 100, ms))
    }

    @Test fun `an older or equal hub place is ignored`() {
        assertEquals(null, Places.fromHub(place(1.0, 40, null, ms - 5000), 1.0, 100, ms))
        assertEquals(null, Places.fromHub(place(1.0, 40, null, ms), 1.0, 100, ms))
    }

    @Test fun `another volume is ignored`() {
        assertEquals(null, Places.fromHub(place(2.0, 40, null, ms + 5000), 1.0, 100, ms))
    }

    @Test fun `a different page count is ignored`() {
        assertEquals(null, Places.fromHub(place(1.0, 40, 180, ms + 5000), 1.0, 179, ms))
        assertEquals(40, Places.fromHub(place(1.0, 40, 180, ms + 5000), 1.0, 180, ms))
    }

    @Test fun `a page out of range is ignored`() {
        assertEquals(null, Places.fromHub(place(1.0, 99, null, ms + 5000), 1.0, 50, ms))
        assertEquals(null, Places.fromHub(place(1.0, 50, null, ms + 5000), 1.0, 50, ms))
        assertEquals(null, Places.fromHub(place(1.0, -1, null, ms + 5000), 1.0, 50, ms))
    }

    @Test fun `float volumes match the way the tablet stores them`() {
        val vol = 3.1f.toDouble()
        assertEquals(9, Places.fromHub(place(vol, 9, null, ms + 1), 3.1f.toDouble(), 20, ms))
        assertEquals(9, Places.fromHub(place(vol, 9, null, ms + 1), 3.1, 20, ms))
    }

    @Test fun `without a page count only a started page is checked`() {
        assertEquals(60, Places.fromHub(place(1.0, 60, 100, ms + 1), 1.0, null, ms))
    }

    @Test fun `epoch seconds on either side compare as time`() {
        assertEquals(5, Places.fromHub(place(1.0, 5, null, ms / 1000 + 10), 1.0, 20, ms / 1000))
    }

    @Test fun `resume takes the newest place of this volume`() {
        assertEquals(6, Places.resume(listOf(place(4.0, 6, null, ms), place(4.0, 2, null, ms - 1), place(5.0, 30, null, ms + 9000)), 4.0, 50))
        assertEquals(null, Places.resume(listOf(null, null), 4.0, 50))
    }

    @Test fun `a place from the future is ignored`() {
        assertEquals(null, Places.fromHub(place(1.0, 40, null, ms + 5000), 1.0, 100, ms, now = ms + 1000))
        assertEquals(40, Places.fromHub(place(1.0, 40, null, ms + 5000), 1.0, 100, ms, now = ms + 5000))
    }

    @Test fun `a fractional volume from a PC double matches the tablet float`() {
        assertEquals(9, Places.fromHub(place(2.1, 9, null, ms + 1), 2.1f.toDouble(), 20, ms))
        assertEquals(9, Places.fromHub(place(2.1f.toDouble(), 9, null, ms + 1), 2.1, 20, ms))
    }
}
