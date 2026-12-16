package kumahon.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ReadingLogTest {
    @TempDir lateinit var dir: File

    @Test fun pagesCountOnceWithTheirTimeAndCharacters() {
        var t = 1_000L
        val f = File(dir, "reading-sessions.json")
        val log = ReadingLog(f) { t }
        val chars = mapOf(0 to 10, 1 to 20, 2 to 30)
        val r = log.open("hanako", "v1")
        r.view(listOf(0)) { chars[it] ?: 0 }
        t += 8_000
        r.view(listOf(1)) { chars[it] ?: 0 }
        t += 300
        r.view(listOf(0)) { chars[it] ?: 0 }
        t += 500_000
        r.view(listOf(1)) { chars[it] ?: 0 }
        t += 5_000
        r.view(listOf(1, 2)) { chars[it] ?: 0 }
        t += 6_000
        r.close { chars[it] ?: 0 }
        val s = ReadingLog(f).sessions().single()
        assertEquals("hanako", s.series)
        assertEquals(1_000L, s.start)
        assertEquals(8_000L + 5_000L + 6_000L, s.ms)
        assertEquals(10 + 20 + 30, s.chars)
        assertEquals(3, s.pages)
        assertEquals(t, s.end)
    }

    @Test fun aSessionWithNothingReadIsNotKept() {
        var t = 0L
        val f = File(dir, "reading-sessions.json")
        val log = ReadingLog(f) { t }
        val r = log.open("hanako", "v1")
        r.view(listOf(0)) { 0 }
        t += 200
        r.close { 0 }
        assertTrue(log.sessions().isEmpty())
        assertTrue(!f.exists())
    }

    @Test fun twoSessionsStaySeparate() {
        var t = 0L
        val f = File(dir, "reading-sessions.json")
        val log = ReadingLog(f) { t }
        for (v in listOf("v1", "v2")) {
            val r = log.open("hanako", v)
            r.view(listOf(0)) { 5 }
            t += 2_000
            r.close { 5 }
            t += 1
        }
        assertEquals(listOf("v1", "v2"), ReadingLog(f).sessions().map { it.volume })
    }
}
