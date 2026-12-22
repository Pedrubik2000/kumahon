package chimahon.settings

import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SharedChaptersTest {
    @Test fun `read chapters travel as short ranges and decimals stay exact`() {
        val read = SharedChapters.ranges(listOf(3.0, 1.0, 2.0, 220.5, 7.0, 9.0, 10.0, -1.0, 2.0))
        assertEquals("1-3,7,9-10,220.5", read)
        assertEquals(listOf(true, true, false, true, false, true, false), listOf(1.0, 3.0, 4.0, 7.0, 8.0, 220.5, 2.5).map { SharedChapters.has(read, it) })
        assertEquals("", SharedChapters.ranges(emptyList()))
        assertEquals(false, SharedChapters.has("", 1.0))
        assertEquals(false, SharedChapters.has("x-y,z", 1.0))
    }

    @Test fun `titles survive their text and devices add up`() {
        val tablet = mapOf(5L to SharedChapters.Title("1-219", mapOf(220.0 to SharedChapters.Page(4, 77)), "Klmanga\t/manga-raw/d/\tダンダダン \"x\"", 2000, mapOf(218.0 to -5L, 370.2 to 6L), 1500))
        val phone = mapOf(5L to SharedChapters.Title("1-220", mapOf(221.0 to SharedChapters.Page(2, 88)), "", 3000), 6L to SharedChapters.Title("1"))
        assertEquals(tablet, SharedChapters.decode(JSONObject(SharedChapters.encode(tablet))))
        val all = SharedChapters.merged(listOf(tablet, phone))
        assertEquals(true, SharedChapters.isRead(all.getValue(5), 220.0))
        assertEquals(false, SharedChapters.isRead(all.getValue(5), 221.0))
        assertEquals(false, SharedChapters.isRead(all.getValue(5), 218.0))
        assertEquals(2, SharedChapters.page(all.getValue(5), 221.0)?.page)
        assertEquals(null, SharedChapters.page(all.getValue(5), 300.0))
        assertEquals("", SharedChapters.pick(all.getValue(5))?.pick)
        assertEquals(null, SharedChapters.pick(all.getValue(6)))
        assertEquals(emptyMap<Long, SharedChapters.Title>(), SharedChapters.decode(null))
    }

    @Test fun `a home part without chapters keeps its old text and one with chapters survives`() {
        val plain = SharedHome.Part(max = mapOf(30L to 15))
        assertEquals("{\"locks\":{},\"max\":{\"30\":15},\"done\":[],\"unread\":[],\"total\":{}}", SharedHome.encode(plain))
        val part = plain.copy(chapters = mapOf(5L to SharedChapters.Title("1-3", mapOf(4.0 to SharedChapters.Page(7, 3)), "Klmanga\t/a/\tb", 9)))
        assertEquals(part, SharedHome.decode(SharedHome.encode(part)))
    }
}
