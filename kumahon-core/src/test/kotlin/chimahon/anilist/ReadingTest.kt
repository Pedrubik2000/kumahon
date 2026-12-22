package chimahon.anilist

import java.io.File
import java.time.Instant
import java.time.ZoneId
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class ReadingTest {
    @TempDir lateinit var dir: File
    private var now = Instant.parse("2026-12-22T08:59:00Z").toEpochMilli()
    private val zone = ZoneId.of("America/New_York")
    private val cadence = Cadence(Speed.WEEKLY, 2)
    private fun store(name: String) = ReadingStore(File(dir, name)) { now }
    private fun ReadingStore.send() = outgoing(JSONObject())

    @Test fun fixture() {
        fun hash(s: String) = Edition.prefix(2, s.length) { byteArrayOf(s[it].code.toByte()) }
        val expected = "17dbe7e10452e11c0b561e0af017e5de6506539776bf24c2c75fd07d4beba62e"
        assertEquals(expected, hash("ab"))
        assertEquals(expected, hash("abc"))
        assertNotEquals(expected, hash("ba"))
        assertNull(hash("a"))
        val limit = Boundary(25, 80, expected)
        assertTrue(limit.allowsVolume(25, 80, expected))
        assertFalse(limit.allowsVolume(25, 81, expected))
        assertFalse(limit.allowsVolume(25, 80, null))
        assertTrue(limit.allowsVolume(24, 120, null))
        assertFalse(limit.allowsChapter("220", 25, false))
        assertTrue(limit.allowsChapter("218", 24, false))
        val ch = Boundary(26, chapter = "220")
        assertTrue(ch.allowsChapter("220", null, false))
        assertFalse(ch.allowsChapter("220.5", null, false))
        assertFalse(ch.allowsChapter("220", null, true))
        assertFalse(ch.allowsVolume(26, 1, null))
    }

    @Test fun failedWriteDoesNotAcknowledgeSettings() {
        val sender = store("sender")
        sender.mode(7, true)
        val payload = sender.send()
        val recipient = store("recipient")
        val tmp = File(dir, "recipient.tmp")
        assertTrue(tmp.mkdir())
        assertThrows(java.io.IOException::class.java) { recipient.incoming(payload) }
        assertNull(recipient.title(7).chapters)
        assertTrue(tmp.delete())
        recipient.incoming(payload)
        recipient.incoming(payload)
        assertEquals(true, store("recipient").title(7).chapters)
    }

    @Test fun overlappingLimitsAndUndoWindow() {
        val a = store("overlap")
        val p = a.pause(7, Boundary(chapter = "220"), Cadence(Speed.WEEKLY, 3), zone)
        val q = a.pause(7, Boundary(25, 80, "proof"), Cadence(Speed.WEEKLY, 4), zone)
        a.enabled(7, false)
        a.mode(7, true)
        assertEquals(2, a.title(7).active(now).size)
        assertEquals(listOf(q), a.title(7).active(p.until))
        assertFalse(p.undoable(p.created - 1))
        now += 600000
        a.undo(7, p)
        assertEquals(listOf(q), a.title(7).active(now))
        val stale = a.send()
        stale.put("kumahon.read1.7.undo." + q.id + ".late", JSONObject().put("t", now + 1).put("by", "b").put("v", (now + 1).toString()))
        a.incoming(stale)
        assertEquals(listOf(q), a.title(7).active(now))
    }

    @Test fun replay() {
        val a = store("a")
        val b = store("b")
        val p = a.pause(7, Boundary(chapter = "220"), cadence, zone)
        val q = b.pause(7, Boundary(25, 80), cadence, zone)
        assertEquals(Instant.parse("2026-12-22T09:00:00Z").toEpochMilli(), p.until)
        val first = a.send()
        a.undo(7, p)
        val cancel = a.send().apply { remove("kumahon.read1.7.pause." + p.id) }
        val parts = listOf(first, b.send(), cancel)
        for (i in parts.indices) for (j in parts.indices) if (i != j) {
            val name = "$i$j"
            for (k in listOf(i, j, 3 - i - j, i, j)) store(name).incoming(parts[k])
            assertEquals(listOf(q), store(name).title(7).active(now))
            assertTrue(store(name).title(7).active(q.until).isEmpty())
        }
    }

    @Test fun settings() {
        val a = store("a")
        val b = store("b")
        a.mode(7, true)
        a.enabled(7, false)
        a.cadence(7, cadence)
        a.mode(-2, true)
        b.mode(7, false, seed = true)
        b.incoming(a.send())
        assertEquals(true, b.title(7).chapters)
        assertEquals(false, b.title(7).enabled)
        assertNull(b.title(-2).chapters)
        b.mode(7, false)
        a.incoming(b.send())
        assertEquals(false, a.title(7).chapters)
        assertEquals(cadence, store("a").title(7).cadence)
        val p = a.pause(7, Boundary(chapter = "220"), Cadence(Speed.WEEKLY, 3), zone)
        now += 600001
        a.undo(7, p)
        assertEquals(listOf(p), a.title(7).active(now))
    }
}
