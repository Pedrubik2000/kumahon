package eu.kanade.tachiyomi.data.ocr

import chimahon.volume.PageNames
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.util.lang.compareToCaseInsensitiveNaturalOrder
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.core.common.util.system.ImageUtil
import java.io.File

class VolumePagesOrderTest {

    @TempDir
    lateinit var tempDir: File

    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    private fun label(b: ByteArray) = if (b.take(4) == png.take(4)) String(b.copyOfRange(8, b.size)) else String(b)

    private fun sniff(f: UniFile) = f.openInputStream().use { it.readNBytes(4).toList() == png.take(4) }

    // ImageUtil cannot initialise on the JVM (its object init reads Resources.getSystem().displayMetrics, null here)
    // and its sniff needs the native decoder, so main's isImage is copied with a fake sniff.
    private fun mainIsImage(name: String?, open: () -> java.io.InputStream): Boolean {
        if (name == null) return false
        if (File(name).extension.equals("cbi", ignoreCase = true)) return true
        return ImageUtil.ImageType.entries.any { it.extension == name.substringAfterLast('.') } ||
            open().use { it.readNBytes(4).toList() == png.take(4) }
    }

    private fun oldOrder(files: List<UniFile>): List<String> = files
        .filter { it.isFile && mainIsImage(it.name) { it.openInputStream() } }
        .sortedWith { f1, f2 -> f1.name.orEmpty().compareToCaseInsensitiveNaturalOrder(f2.name.orEmpty()) }
        .map { label(it.openInputStream().use { s -> s.readBytes() }) }

    @Test
    fun `directory pages keep the order and set of main`(): Unit {
        listOf(
            "10.jpg", "2.jpg", "1.png", "009.webp", "a.jpg", "B.jpg", "p-02.png", "P-1.png",
            "cover.cbi", "Z.CBI", "3.avif", "4.gif", "5.heif", "6.jxl", "007 .jpg", "07.jpg",
        ).forEach { File(tempDir, it).writeText(it) }
        File(tempDir, "scan.bin").writeBytes(png + "scan.bin".toByteArray())
        File(tempDir, "page.JPG").writeBytes(png + "page.JPG".toByteArray())
        File(tempDir, "notes.txt").writeText("hello")
        File(tempDir, "sub.png").mkdir()

        val real = UniFile.fromFile(tempDir)!!.listFiles()!!.toList()
        val nameless = mockk<UniFile> {
            every { isFile } returns true
            every { name } returns null
            every { openInputStream() } answers { (png + "nameless".toByteArray()).inputStream() }
        }
        val dir = mockk<UniFile> { every { listFiles() } returns (real + nameless).toTypedArray() }

        val old = oldOrder(real + nameless)
        val pages = DirectoryPages(dir, ::sniff)

        assertEquals(18, old.size)
        assertEquals(old.sortedBy { it != "cover.cbi" }, (0 until pages.count).map { label(pages.bytes(it)) })
    }

    @Test
    fun `extensions are the reader's image types`() {
        assertEquals(ImageUtil.ImageType.entries.map { it.extension }.toSet() + "jpeg", PageNames.extensions)
    }
}
