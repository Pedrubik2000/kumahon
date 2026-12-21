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

    private fun pack(dir: File, vararg files: Pair<String, ByteArray>) = File(dir, "pack.zip").apply {
        java.util.zip.ZipOutputStream(outputStream()).use { z ->
            files.forEach { (name, bytes) ->
                val e = java.util.zip.ZipEntry(name).apply {
                    method = java.util.zip.ZipEntry.STORED
                    size = bytes.size.toLong()
                    crc = java.util.zip.CRC32().apply { update(bytes) }.value
                }
                z.putNextEntry(e); z.write(bytes); z.closeEntry()
            }
        }
    }

    @Test
    fun `a pack with good pages and empty files that are no pages is accepted at once`(@TempDir dir: File) {
        val page = ByteArray(100) { 1 }
        val pack = pack(dir, "v01/001.jpg" to page, "v01/002.jpg" to page, "v01/note.txt" to ByteArray(0), "v01/Thumbs.db" to ByteArray(100))
        var runs = 0
        val ex = extractPages(pack) { unpackDir(dir, runs++) }
        assertEquals(1, runs)
        assertEquals(4, ex.files.size)
        assertFalse(hasEmptyPage(ex.files))
    }

    @Test
    fun `a compressed zip pack unpacks byte for byte`(@TempDir dir: File) {
        val page = ByteArray(200_000) { (it / 7).toByte() }
        val pack = File(dir, "pack.zip")
        java.util.zip.ZipOutputStream(pack.outputStream()).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("v01/001.jpg")); z.write(page); z.closeEntry()
        }
        assertEquals(true, pack.length() < page.size / 2)
        val ex = extractPages(pack) { unpackDir(dir, 0) }
        assertEquals(emptyList<Int>(), ex.failed)
        assertFalse(ex.cut)
        assertEquals(true, page.contentEquals(ex.files.single().second.readBytes()))
    }

    @Test
    fun `a pack with an empty page is unpacked twice and still told as empty`(@TempDir dir: File) {
        val pack = pack(dir, "v01/001.jpg" to ByteArray(100) { 1 }, "v01/002.jpg" to ByteArray(100))
        var runs = 0
        val ex = extractPages(pack) { unpackDir(dir, runs++) }
        assertEquals(2, runs)
        assertEquals(true, hasEmptyPage(ex.files))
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
