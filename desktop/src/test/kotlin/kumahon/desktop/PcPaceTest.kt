package kumahon.desktop

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class PcPaceTest {
    @TempDir lateinit var dir: File

    @AfterEach fun settle() = awaitWrites()

    @Test fun aVolumeIsFinishedOnTheLastPageOfASpreadToo() {
        assertFalse(finished(3, 1, 10))
        assertTrue(finished(9, 1, 10))
        assertTrue(finished(8, 2, 10))
        assertFalse(finished(7, 2, 10))
        assertTrue(finished(0, 1, 1))
    }

    @Test fun theOutboxKeepsTheHighestVolumeAndRetriesAfterAFailure() {
        val sent = ArrayList<Pair<Long, Int>>()
        var online = false
        val f = File(dir, "v.json")
        val box = VolumeOutbox(f) { id, v -> if (!online) error("offline"); sent += id to v }
        box.add(7, 2)
        box.add(7, 5)
        box.add(7, 3)
        runBlocking { box.flush() }
        awaitWrites()
        assertEquals(mapOf(7L to 5), VolumeOutbox(f) { _, _ -> }.pending())
        online = true
        runBlocking { box.flush() }
        assertEquals(listOf(7L to 5), sent)
        assertEquals(emptyMap<Long, Int>(), box.pending())
    }

    @Test fun oneFailingEntryDoesNotBlockTheOthersAndALateFinishIsSent() {
        val sent = ArrayList<Pair<Long, Int>>()
        lateinit var box: VolumeOutbox
        box = VolumeOutbox(File(dir, "v.json")) { id, v ->
            if (id == 1L) error("no")
            sent += id to v
            if (id == 2L && v == 3) box.add(4, 1)
        }
        box.add(1, 1)
        box.add(2, 3)
        runBlocking { box.flush() }
        assertEquals(listOf(2L to 3, 4L to 1), sent)
        assertEquals(mapOf(1L to 1), box.pending())
    }

    @Test fun anUnreadableFileIsKeptAsBadAndOneBadEntryIsSkipped() {
        val f = File(dir, "v.json")
        f.writeText("{\"7\":3,\"x\":\"y\",\"8\":")
        assertEquals(emptyMap<Long, Int>(), VolumeOutbox(f) { _, _ -> }.pending())
        assertTrue(dir.listFiles()!!.any { it.name.startsWith("v.json.bad-") })
        val g = File(dir, "p.json")
        g.writeText("{\"9\":\"ok\",\"10\":{\"a\":1}}")
        assertEquals(mapOf(9L to "ok"), PaceFile(g).readAll().filterKeys { it == 9L })
    }

    @Test fun paceStateIsKeptInAFileAndABadEntryIsBackedUp() {
        val f = File(dir, "pace.json")
        PaceFile(f).write(9, "{\"pending\":3}")
        awaitWrites()
        assertEquals(mapOf(9L to "{\"pending\":3}"), PaceFile(f).readAll())
        PaceFile(f).backup(9, "bad", RuntimeException())
        awaitWrites()
        assertEquals(1, PaceFile(f).readAll().size)
        assertTrue(f.readText().contains("bak_9"))
    }

    @Test fun mediaIdComesFromLinksJson() {
        File(dir, "links.json").writeText("{\"Frieren\":42}")
        val p = PlaceStore(File(dir, "places.json"), File(dir, "links.json"))
        assertEquals(42L, p.mediaId("Frieren"))
        assertNull(p.mediaId("Other"))
    }
}
