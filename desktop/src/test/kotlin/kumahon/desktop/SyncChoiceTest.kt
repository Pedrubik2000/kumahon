package kumahon.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class SyncChoiceTest {
    @TempDir lateinit var dir: File

    @Test fun notAskedYetDoesNotSyncAndTheAnswerIsKept() {
        val f = File(dir, "sync-choice")
        val c = SyncChoice(f)
        assertEquals(null, c.value)
        assertFalse(c.syncs)
        c.set(SyncChoice.NONE)
        assertFalse(SyncChoice(f).syncs)
        assertEquals(SyncChoice.NONE, SyncChoice(f).value)
        c.set(SyncChoice.KUMAPIE)
        assertTrue(SyncChoice(f).syncs)
    }
}
