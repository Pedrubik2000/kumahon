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

    @Test
    fun `loose pages become one cbz, in page order, with no part file left`(@TempDir dir: File) {
        val pages = listOf("002.jpg", "001.jpg", "010.jpg").map { it to File(dir, "src_$it").apply { writeText(it) } }
        val cbz = File(dir, "Vol. 03.cbz")
        zipPages(pages, cbz)
        java.util.zip.ZipFile(cbz).use { z -> assertEquals(listOf("001.jpg", "002.jpg", "010.jpg"), z.entries().toList().map { it.name }) }
        assertFalse(File(dir, "Vol. 03.cbz.kumahon.part").exists())
    }

    @Test
    fun `a name taken by another linked title gets the media id`() {
        assertEquals("Berserk", freeFolder("Berserk", 5, mapOf("Berserk" to 5L)))
        assertEquals("Berserk", freeFolder("Berserk", 5, emptyMap()))
        assertEquals("Berserk (5)", freeFolder("Berserk", 5, mapOf("Berserk" to 9L)))
    }

    @Test
    fun `two archives of one name unpack apart`() {
        val tmp = File("t")
        assertEquals(false, unpackDir(tmp, 0) == unpackDir(tmp, 1))
    }

    @Test
    fun `a partly filled folder is told to the library, an empty one is not`() {
        assertEquals(true, lands(ok = true, placed = false))
        assertEquals(true, lands(ok = false, placed = true))
        assertEquals(false, lands(ok = false, placed = false))
    }

    @Test
    fun `the Real-Debrid torrent goes on a cancel or a last failure, not between retries`() {
        assertEquals(true, dropsRdTorrent(true, chimahon.fetch.FetchJob.State.QUEUED))
        assertEquals(true, dropsRdTorrent(false, chimahon.fetch.FetchJob.State.FAILED))
        assertEquals(false, dropsRdTorrent(false, chimahon.fetch.FetchJob.State.QUEUED))
        assertEquals(false, dropsRdTorrent(false, chimahon.fetch.FetchJob.State.RUNNING))
    }

    @Test
    fun `only a process with the saved path and start time is ours`() {
        val at = java.time.Instant.ofEpochMilli(1234)
        assertEquals(true, isOurs("C:/k/torrsrv.exe\n1234", "C:/k/torrsrv.exe", at))
        assertEquals(false, isOurs("C:/k/torrsrv.exe\n1234", "C:/other/torrsrv.exe", at))
        assertEquals(false, isOurs("C:/k/torrsrv.exe\n1234", "C:/k/torrsrv.exe", java.time.Instant.ofEpochMilli(99)))
        assertEquals(false, isOurs("C:/k/torrsrv.exe\n", "C:/k/torrsrv.exe", at))
        assertEquals(false, isOurs("", null, null))
    }

    @Test
    fun `a stale pid file of another program is left alone`(@TempDir dir: File) {
        File(dir, "${ProcessHandle.current().pid()}.pid").writeText("x")
        killStale(dir)
        assertEquals(true, ProcessHandle.current().isAlive)
    }
}
