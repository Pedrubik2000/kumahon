package kumahon.desktop

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ReaderTest {
    private val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1)
    private val junk = byteArrayOf(0, 5, 0x16, 7, 0, 0, 0, 0, 0x4D, 0x61, 0x63)

    private fun zip(f: File, vararg names: String): File {
        ZipOutputStream(f.outputStream()).use { z ->
            for (n in names) { z.putNextEntry(ZipEntry(n)); if (!n.endsWith("/")) z.write(if (n.endsWith(".xml")) junk else jpg); z.closeEntry() }
        }
        return f
    }

    @Test fun folderOrderAndCoverFirst(@TempDir dir: File): Unit {
        for (n in listOf("10.png", "2.png", "1.png", "00.jpg", "cover.jpg", "notes.txt", "Scan.JPEG", "plain", "Junk.JPEG", "._x.jpeg")) File(dir, n).writeBytes(if (n.startsWith("Junk") || n.startsWith("._") || n == "notes.txt") junk else jpg)
        File(dir, "sub").mkdir()
        openVolume(dir, File(dir, "cache"))!!.use { p ->
            assertEquals(listOf("cover.jpg", "00.jpg", "1.png", "2.png", "10.png", "plain", "Scan.JPEG"), p.names)
            assertEquals(7, p.count)
            assertEquals(jpg.toList(), p.bytes(0).toList())
        }
    }

    @Test fun zipAndCbzSameOrderAndSkipDirectories(@TempDir dir: File): Unit {
        val names = arrayOf("v1/", "v1/p10.jpg", "v1/p2.jpg", "v1/!cover.jpg", "v1/p1.JPG", "v1/info.xml")
        for (ext in listOf("cbz", "zip")) {
            openVolume(zip(File(dir, "a.$ext"), *names), File(dir, "cache"))!!.use { p ->
                assertEquals(listOf("v1/!cover.jpg", "v1/p1.JPG", "v1/p2.jpg", "v1/p10.jpg"), p.names)
                assertEquals(jpg.toList(), p.bytes(3).toList())
            }
        }
    }

    @Test fun zipKeepsExtensionlessImagesAndDropsMacJunk(@TempDir dir: File): Unit {
        val f = File(dir, "m.cbz")
        ZipOutputStream(f.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("__MACOSX/._001.jpeg")); z.write(junk); z.closeEntry()
            z.putNextEntry(ZipEntry("001.jpeg")); z.write(jpg); z.closeEntry()
            z.putNextEntry(ZipEntry("page2")); z.write(jpg); z.closeEntry()
            z.putNextEntry(ZipEntry("Scan.JPEG")); z.write(junk); z.closeEntry()
        }
        openVolume(f, File(dir, "cache"))!!.use { assertEquals(listOf("001.jpeg", "page2"), it.names) }
    }

    @Test fun shiftJisZipNames(@TempDir dir: File): Unit {
        val f = File(dir, "j.zip")
        ZipOutputStream(f.outputStream(), java.nio.charset.Charset.forName("MS932")).use { z ->
            z.putNextEntry(ZipEntry("ページ02.jpg")); z.write(jpg); z.closeEntry()
            z.putNextEntry(ZipEntry("ページ01.jpg")); z.write(jpg); z.closeEntry()
        }
        openVolume(f, File(dir, "cache"))!!.use { assertEquals(listOf("ページ01.jpg", "ページ02.jpg"), it.names) }
    }

    @Test fun unknownFileIsNotAVolume(@TempDir dir: File): Unit {
        val f = File(dir, "a.pdf").also { it.writeBytes(jpg) }
        assertNull(openVolume(f, File(dir, "cache")))
        assertTrue(!isVolume(f))
    }

    @Test fun rar4SampleReadsInOrder(@TempDir dir: File): Unit {
        val f = File("C:/dojo/work/kumahon/hanako/v1.rar")
        assumeTrue(f.isFile)
        openVolume(f, File(dir, "cache"))!!.use { p ->
            assertEquals(184, p.count)
            assertNull(p.damaged)
            assertTrue(p.names[0].endsWith("!cover.jpeg"))
            assertTrue(p.names[1].endsWith("000.jpeg"))
            assertEquals(0xFF.toByte(), p.bytes(5)[0])
            assertTrue(p.names.zipWithNext().all { (a, b) -> a.substringBeforeLast('/') == b.substringBeforeLast('/') })
        }
        assertEquals(0, File(dir, "cache").listFiles().orEmpty().size)
    }

    @Test fun rar5SampleReads(@TempDir dir: File): Unit {
        val f = File("C:/dojo/work/kumahon/v26/v26.rar")
        assumeTrue(f.isFile)
        openVolume(f, File(dir, "cache"))!!.use { p ->
            assertTrue(p.count > 100)
            assertEquals(listOf(0xFF.toByte(), 0xD8.toByte()), p.bytes(3).take(2))
            assertEquals("cut short: ${p.count} pages", p.damaged)
            assertTrue(p.bytes(p.count - 1).isNotEmpty())
        }
    }

    @Test fun rar5ChecksumErrorIsMarkedDamaged(@TempDir dir: File): Unit {
        val f = File("C:/dojo/work/kumahon/rd-test/ChenSaman_24.rar")
        assumeTrue(f.isFile)
        openVolume(f, File(dir, "cache"))!!.use { p ->
            assertTrue(p.count > 5)
            assertNotNull(p.damaged)
        }
    }

    private fun stored(f: File, vararg entries: Pair<String, ByteArray>): File {
        ZipOutputStream(f.outputStream()).use { z ->
            for ((n, b) in entries) {
                val e = ZipEntry(n)
                e.method = ZipEntry.STORED
                e.size = b.size.toLong()
                e.compressedSize = b.size.toLong()
                e.crc = java.util.zip.CRC32().also { it.update(b) }.value
                z.putNextEntry(e); z.write(b); z.closeEntry()
            }
        }
        return f
    }

    private val isPage = { n: String, h: ByteArray -> chimahon.volume.PageNames.isPage(n) { h } }

    @Test fun emptyPageKeepsItsIndex(@TempDir dir: File): Unit {
        val z = stored(File(dir, "e.zip"), "a.jpg" to jpg, "x.jpg" to ByteArray(0), "b.jpg" to jpg, "n.txt" to ByteArray(0))
        val out = File(dir, "out").also { it.mkdirs() }
        val got = LibArchive.extract(z, out, isPage)
        assertEquals(listOf("a.jpg", "x.jpg", "b.jpg"), got.files.map { it.first })
        assertEquals(0L, got.files[1].second.length())
        assertTrue(!got.cut && got.failed.isEmpty())
    }

    @Test fun entryCutAtOnceIsKeptEmpty(@TempDir dir: File): Unit {
        val big = ByteArray(200_000) { 1 }.also { it[0] = 0xFF.toByte(); it[1] = 0xD8.toByte(); it[2] = 0xFF.toByte() }
        val whole = stored(File(dir, "w.zip"), "a.jpg" to jpg, "b.jpg" to big).readBytes()
        val cutAt = whole.size - 199_000
        val z = File(dir, "c.zip").also { it.writeBytes(whole.copyOf(cutAt)) }
        val out = File(dir, "out").also { it.mkdirs() }
        val got = LibArchive.extract(z, out, isPage)
        assertEquals(listOf("a.jpg", "b.jpg"), got.files.map { it.first })
        assertTrue(got.cut)
        assertEquals(0L, got.files[1].second.length())
    }

    @Test fun misnamedArchivesStillOpen(@TempDir dir: File): Unit {
        val z = zip(File(dir, "a.rar"), "p1.jpg", "p2.jpg")
        openVolume(z, File(dir, "cache"))!!.use { assertEquals(2, it.count) }
        val rar = File("C:/dojo/work/kumahon/v26/v26.rar")
        assumeTrue(rar.isFile)
        val wrong = rar.copyTo(File(dir, "b.cbz"))
        openVolume(wrong, File(dir, "cache"))!!.use { assertTrue(it.count > 100) }
    }

    @Test fun libraryListsSeriesAndVolumesInOrder(@TempDir dir: File): Unit {
        File(dir, "B/v2").mkdirs(); File(dir, "B/v10.cbz").writeBytes(jpg); File(dir, "B/v1.rar").writeBytes(jpg); File(dir, "B/x.txt").writeBytes(jpg)
        File(dir, "A").mkdirs(); File(dir, "A/v1.zip").writeBytes(jpg)
        File(dir, "empty").mkdirs()
        val all = listLibrary(dir)
        assertEquals(listOf("A", "B"), all.map { it.name })
        assertEquals(listOf("v1.rar", "v2", "v10.cbz"), all[1].volumes.map { it.name })
        assertEquals("v10", volumeLabel(File("v10.cbz")))
        assertEquals(File("/d", "library"), libraryDir(File("/d")))
    }

    @Test fun keys(): Unit {
        assertEquals(ReaderKey.Forward, readerKey(Key.DirectionLeft))
        assertEquals(ReaderKey.Back, readerKey(Key.DirectionRight))
        assertEquals(ReaderKey.Forward, readerKey(Key.PageDown))
        assertEquals(ReaderKey.Back, readerKey(Key.PageUp))
        assertEquals(ReaderKey.First, readerKey(Key.MoveHome))
        assertEquals(ReaderKey.Last, readerKey(Key.MoveEnd))
        assertEquals(ReaderKey.Exit, readerKey(Key.Escape))
        assertEquals(ReaderKey.Fullscreen, readerKey(Key.F11))
        assertNull(readerKey(Key.A))
        assertEquals(ReaderKey.Forward, tapKey(10f, 300f)); assertEquals(ReaderKey.Back, tapKey(290f, 300f)); assertNull(tapKey(150f, 300f))
    }

    @Test fun wheelTurnsOnePagePerGesture(): Unit {
        val w = WheelGate()
        assertEquals(ReaderKey.Forward, w.feed(1f, 0))
        assertNull(w.feed(1f, 100))
        assertNull(w.feed(1f, 200))
        assertEquals(ReaderKey.Forward, w.feed(1f, 600))
        assertNull(w.feed(0.4f, 5000)); assertNull(w.feed(0.4f, 5050))
        assertEquals(ReaderKey.Forward, w.feed(0.4f, 5100))
        assertNull(w.feed(-1f, 5150))
        assertEquals(ReaderKey.Back, w.feed(-1f, 9000))
    }

    @Test fun onePageMoves(): Unit {
        assertEquals(1, move(ReaderKey.Forward, 0, 5, 1))
        assertEquals(4, move(ReaderKey.Forward, 4, 5, 1))
        assertEquals(0, move(ReaderKey.Back, 0, 5, 1))
        assertEquals(2, move(ReaderKey.Back, 3, 5, 1))
        assertEquals(0, move(ReaderKey.First, 3, 5, 1))
        assertEquals(4, move(ReaderKey.Last, 0, 5, 1))
        assertEquals(0, move(ReaderKey.Last, 0, 0, 1))
        assertEquals(3, move(ReaderKey.Exit, 3, 5, 1))
    }

    @Test fun twoPageSpreadsKeepCoverAlone(): Unit {
        assertEquals(1, move(ReaderKey.Forward, 0, 6, 2))
        assertEquals(3, move(ReaderKey.Forward, 1, 6, 2))
        assertEquals(5, move(ReaderKey.Forward, 3, 6, 2))
        assertEquals(5, move(ReaderKey.Forward, 5, 6, 2))
        assertEquals(3, move(ReaderKey.Forward, 3, 5, 2))
        assertEquals(3, move(ReaderKey.Back, 5, 6, 2))
        assertEquals(0, move(ReaderKey.Back, 1, 6, 2))
        assertEquals(5, move(ReaderKey.Last, 0, 6, 2))
        assertEquals(3, move(ReaderKey.Last, 0, 5, 2))
        assertEquals(1, spreadStart(2, 2))
        assertEquals(2, spreadStart(2, 1))
        assertEquals(0, spreadStart(0, 2))
        assertEquals(7, spreadStart(7, SCROLL))
    }

    @Test fun scrollPagesFitTheWindowOrItsWidth() {
        val box = Size(1600f, 900f)
        val page = Size(1000f, 1500f)
        fun r(s: Size) = Math.round(s.width) to Math.round(s.height)
        assertEquals(600 to 900, r(scrollPageSize(box, page, fitWidth = false)))
        assertEquals(1600 to 2400, r(scrollPageSize(box, page, fitWidth = true)))
        assertEquals(Size(1600f, 900f), scrollPageSize(box, null, fitWidth = true))
        assertEquals(Size(1600f, 900f), scrollPageSize(box, Size(0f, 0f), fitWidth = false))
    }

    @Test fun scrollCurrentPageIsTheOneUnderTheLine() {
        val items = listOf(Triple(4, -500, 900), Triple(5, 408, 900), Triple(6, 1316, 900))
        assertEquals(4, pageAt(items, 300))
        assertEquals(5, pageAt(items, 500))
        assertEquals(4, pageAt(items, 402))
        assertEquals(4, pageAt(items, -900))
        assertNull(pageAt(emptyList(), 300))
    }
}
