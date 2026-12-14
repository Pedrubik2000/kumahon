package kumahon.desktop

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class PcPaceTest {
    @TempDir lateinit var dir: File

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
        assertEquals(mapOf(7L to 5), VolumeOutbox(f) { _, _ -> }.pending())
        online = true
        runBlocking { box.flush() }
        assertEquals(listOf(7L to 5), sent)
        assertEquals(emptyMap<Long, Int>(), box.pending())
    }

    @Test fun paceStateIsKeptInAFileAndABadEntryIsBackedUp() {
        val f = File(dir, "pace.json")
        PaceFile(f).write(9, "{\"pending\":3}")
        assertEquals(mapOf(9L to "{\"pending\":3}"), PaceFile(f).readAll())
        PaceFile(f).backup(9, "bad", RuntimeException())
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
