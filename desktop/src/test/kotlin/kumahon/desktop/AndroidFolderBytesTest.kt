package kumahon.desktop

import chimahon.HoshiDicts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.security.MessageDigest

class AndroidFolderBytesTest {
    @Test fun importedFolderIsByteIdenticalToTheAndroidImport(@TempDir dir: File): Unit {
        assumeTrue(HoshiLoader.available(), "hoshidicts_jni.dll not built: run desktop\\native\\build.bat")
        HoshiLoader.install(File(System.getProperty("java.io.tmpdir"), "kumahon-native-test"))
        val zip = File(dir, "tiny.zip").apply { writeBytes(AndroidFolderBytesTest::class.java.getResourceAsStream("/tiny-yomitan.zip")!!.use { it.readBytes() }) }
        val out = File(dir, "out").apply { mkdirs() }
        assertTrue(HoshiDicts.importDictionary(zip.absolutePath, out.absolutePath).success)
        val folder = out.listFiles()!!.single { it.isDirectory }
        val actual = folder.walkTopDown().filter { it.isFile }.map { f ->
            val hash = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
            "$hash  ${f.relativeTo(folder).invariantSeparatorsPath}"
        }.sorted().toList()
        val expected = AndroidFolderBytesTest::class.java.getResourceAsStream("/tiny-yomitan.android.sha256")!!.use { it.readBytes().toString(Charsets.UTF_8) }.lines().filter { it.isNotBlank() }.sorted()
        assertEquals(expected, actual)
    }
}
