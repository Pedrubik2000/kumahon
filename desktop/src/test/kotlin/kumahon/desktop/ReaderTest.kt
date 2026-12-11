package kumahon.desktop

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
    private val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1)

    private fun zip(f: File, vararg names: String): File {
        ZipOutputStream(f.outputStream()).use { z ->
            for (n in names) { z.putNextEntry(ZipEntry(n)); if (!n.endsWith("/")) z.write(jpg); z.closeEntry() }
        }
        return f
    }

    @Test fun folderOrderAndCoverFirst(@TempDir dir: File): Unit {
        for (n in listOf("10.png", "2.png", "1.png", "00.jpg", "cover.jpg", "notes.txt", "Scan.JPEG")) File(dir, n).writeBytes(jpg)
        File(dir, "sub").mkdir()
        openVolume(dir)!!.use { p ->
            assertEquals(listOf("cover.jpg", "00.jpg", "1.png", "2.png", "10.png", "Scan.JPEG"), p.names)
            assertEquals(6, p.count)
            assertEquals(jpg.toList(), p.bytes(0).toList())
        }
    }

    @Test fun zipAndCbzSameOrderAndSkipDirectories(@TempDir dir: File): Unit {
        val names = arrayOf("v1/", "v1/p10.jpg", "v1/p2.jpg", "v1/!cover.jpg", "v1/p1.JPG", "v1/info.xml")
        for (ext in listOf("cbz", "zip")) {
            openVolume(zip(File(dir, "a.$ext"), *names))!!.use { p ->
                assertEquals(listOf("v1/!cover.jpg", "v1/p1.JPG", "v1/p2.jpg", "v1/p10.jpg"), p.names)
                assertEquals(jpg.toList(), p.bytes(3).toList())
            }
        }
    }

    @Test fun unknownFileIsNotAVolume(@TempDir dir: File): Unit {
        val f = File(dir, "a.pdf").also { it.writeBytes(jpg) }
        assertNull(openVolume(f))
        assertTrue(!isVolume(f))
    }

    @Test fun rar4SampleReadsInOrder(): Unit {
        val f = File("C:/dojo/work/kumahon/hanako/v1.rar")
        assumeTrue(f.isFile)
        openVolume(f)!!.use { p ->
            assertEquals(184, p.count)
            assertTrue(p.names[0].endsWith("!cover.jpeg"))
            assertTrue(p.names[1].endsWith("000.jpeg"))
            assertEquals(0xFF.toByte(), p.bytes(5)[0])
        }
    }

    @Test fun rar5SampleReads(): Unit {
        val f = File("C:/dojo/work/kumahon/v26/v26.rar")
        assumeTrue(f.isFile)
        openVolume(f)!!.use { p ->
            assertTrue(p.count > 100)
            assertEquals(listOf(0xFF.toByte(), 0xD8.toByte()), p.bytes(3).take(2))
        }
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
        assertNotNull(wheelKey(1f)); assertEquals(ReaderKey.Forward, wheelKey(1f)); assertEquals(ReaderKey.Back, wheelKey(-1f)); assertNull(wheelKey(0f))
        assertEquals(ReaderKey.Forward, tapKey(10f, 300f)); assertEquals(ReaderKey.Back, tapKey(290f, 300f)); assertNull(tapKey(150f, 300f))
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
    }
}
