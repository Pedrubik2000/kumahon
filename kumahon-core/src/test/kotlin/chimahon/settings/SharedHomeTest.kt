package chimahon.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SharedHomeTest {
    private val now = 1_800_000_000_000L
    private val tablet = SharedHome.Part(locks = mapOf(1L to now + 1000, 2L to now - 1000), max = mapOf(30L to 15), done = setOf(40L), unread = setOf(41L, 42L))
    private val phone = SharedHome.Part(max = mapOf(30L to 16, 31L to 4))

    @Test fun `each device keeps its own part and reads the others'`() {
        val fromTablet = SharedHome.withMine(null, "SM-T970", tablet)
        val both = SharedHome.withMine(fromTablet, "Pixel 8a", phone)
        assertEquals(tablet, SharedHome.mine(both, "SM-T970"))
        assertEquals(phone, SharedHome.mine(both, "Pixel 8a"))
        assertEquals(mapOf(1L to now + 1000), SharedHome.othersLocks(both, "Pixel 8a", now))
        assertEquals(emptyMap<Long, Long>(), SharedHome.othersLocks(both, "SM-T970", now))
        assertEquals(mapOf(30L to 15), SharedHome.othersMax(both, "Pixel 8a"))
        assertEquals(mapOf(30L to 16, 31L to 4), SharedHome.othersMax(both, "SM-T970"))
        assertEquals(setOf(40L), SharedHome.othersDone(both, "Pixel 8a"))
        assertEquals(setOf(41L, 42L), SharedHome.othersUnread(both, "Pixel 8a"))
        assertEquals(emptySet<Long>(), SharedHome.othersDone(both, "SM-T970"))
    }

    @Test fun `the same parts give the same text, so an unchanged part sends nothing`() {
        val a = SharedHome.withMine(SharedHome.withMine(null, "B", phone), "A", tablet)
        val b = SharedHome.withMine(SharedHome.withMine(null, "A", tablet), "B", phone)
        assertEquals(a, b)
        assertEquals(a, SharedHome.withMine(a, "A", SharedHome.mine(a, "A")!!))
    }

    @Test fun `a newer part from the other device replaces only that device's part`() {
        val old = SharedHome.withMine(SharedHome.withMine(null, "A", tablet), "B", phone)
        val theirs = SharedHome.withMine(old, "A", SharedHome.Part())
        val mineAgain = SharedHome.withMine(theirs, "B", phone)
        assertEquals(SharedHome.Part(), SharedHome.mine(mineAgain, "A"))
        assertEquals(phone, SharedHome.mine(mineAgain, "B"))
    }

    @Test fun `nothing or bad text reads as no parts`() {
        assertEquals(emptyMap<String, SharedHome.Part>(), SharedHome.decode(null))
        assertEquals(emptyMap<String, SharedHome.Part>(), SharedHome.decode("not json"))
    }
}
