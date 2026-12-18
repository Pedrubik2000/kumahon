package kumahon.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class FileWatchTest {
    @TempDir lateinit var dir: File

    @Test
    fun firesOncePerRealChangeAndNeverForAnUntouchedFile() {
        val f = File(dir, "hachidori-settings.json").apply { writeText("{}") }
        var fired = 0
        val w = FileWatch(f) { fired++ }
        assertFalse(w.check())
        assertFalse(w.check())
        f.writeText("""{"hd.p.ja.anki":1}""")
        assertTrue(w.check())
        assertFalse(w.check())
        assertEquals(1, fired)
    }

    @Test
    fun aFileThatAppearsLaterCounts() {
        val f = File(dir, "later.json")
        var fired = 0
        val w = FileWatch(f) { fired++ }
        assertFalse(w.check())
        f.writeText("{}")
        assertTrue(w.check())
        assertEquals(1, fired)
    }
}
