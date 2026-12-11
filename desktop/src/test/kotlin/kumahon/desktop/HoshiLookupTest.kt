package kumahon.desktop

import chimahon.HoshiDicts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class HoshiLookupTest {
    @Test fun importsATinyDictionaryAndDeinflects(@TempDir dir: File): Unit {
        assumeTrue(HoshiLoader.available(), "hoshidicts_jni.dll not built: run desktop\\native\\build.bat")
        HoshiLoader.install(File(System.getProperty("java.io.tmpdir"), "kumahon-native-test"))
        val zip = File(dir, "tiny.zip").apply { writeBytes(HoshiLookupTest::class.java.getResourceAsStream("/tiny-yomitan.zip")!!.use { it.readBytes() }) }
        val out = File(dir, "dicts").apply { mkdirs() }
        val r = HoshiDicts.importDictionary(zip.absolutePath, out.absolutePath)
        assertTrue(r.success, r.title)
        assertEquals(3L, r.termCount)
        val session = HoshiDicts.createLookupObject()
        try {
            HoshiDicts.rebuildQuery(session, arrayOf(out.listFiles()!!.single().absolutePath), emptyArray(), emptyArray(), emptyArray())
            val eaten = HoshiDicts.lookup(session, "食べた", 20, 25).first()
            assertEquals("食べた", eaten.matched)
            assertEquals("食べる", eaten.deinflected)
            assertEquals("-た", eaten.process.single().name)
            val seen = HoshiDicts.lookup(session, "見られる", 20, 25).first()
            assertEquals("見る", seen.term.expression)
            assertEquals("みる", seen.term.reading)
            assertTrue(seen.process.isNotEmpty())
        } finally {
            HoshiDicts.destroyLookupObject(session)
        }
    }
}
