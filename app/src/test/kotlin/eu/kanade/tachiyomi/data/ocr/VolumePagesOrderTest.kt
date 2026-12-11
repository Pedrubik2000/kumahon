package eu.kanade.tachiyomi.data.ocr

import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.util.lang.compareToCaseInsensitiveNaturalOrder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class VolumePagesOrderTest {

    @TempDir
    lateinit var tempDir: File

    private fun oldOrder(dir: UniFile): List<String> = dir.listFiles()
        ?.filter { it.isFile && nameIsImage(it.name) }
        ?.sortedWith { f1, f2 -> f1.name.orEmpty().compareToCaseInsensitiveNaturalOrder(f2.name.orEmpty()) }
        ?.map { it.name.orEmpty() }
        ?: emptyList()

    @Test
    fun `directory pages keep the order and set of the old provider`(): Unit {
        listOf(
            "10.jpg", "2.jpg", "1.png", "009.webp", "a.jpg", "B.jpg", "p-02.png", "P-1.png",
            "cover.cbi", "Z.CBI", "3.avif", "4.gif", "5.heif", "6.jxl", "007 .jpg", "07.jpg",
        ).forEach { File(tempDir, it).writeText(it) }
        File(tempDir, "sub.png").mkdir()

        val dir = UniFile.fromFile(tempDir)!!
        val old = oldOrder(dir)
        val pages = DirectoryPages(dir)

        assertEquals(16, old.size)
        assertEquals(old, (0 until pages.count).map { String(pages.bytes(it)) })
    }
}

private fun nameIsImage(name: String?): Boolean {
    if (name == null) return false
    if (File(name).extension.equals("cbi", ignoreCase = true)) return true
    return listOf("avif", "gif", "heif", "jpg", "jxl", "png", "webp").any { it == name.substringAfterLast('.') }
}
