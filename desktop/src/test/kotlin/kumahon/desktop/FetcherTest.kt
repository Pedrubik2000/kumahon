package kumahon.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class FetcherTest {
    @Test
    fun `folder names lose what Windows refuses`() {
        assertEquals("Re_Zero_ Starting Life", folderFor("Re:Zero? Starting Life..."))
        assertEquals("Untitled", folderFor(" . "))
    }

    @Test
    fun `a file lands whole or not at all`(@TempDir dir: File) {
        val from = File(dir, "a.tmp").apply { writeText("x") }
        val to = File(dir, "Vol. 01.cbz")
        moveInto(from, to)
        assertEquals("x", to.readText())
        assertFalse(from.exists())
        assertEquals(listOf("Vol. 01.cbz"), dir.list()!!.toList())
    }

    @Test
    fun `the library folder size counts every file`(@TempDir dir: File) {
        File(dir, "a").writeText("123")
        File(dir, "s").mkdirs()
        File(dir, "s/b").writeText("45")
        assertEquals(5L, folderBytes(dir))
    }
}
