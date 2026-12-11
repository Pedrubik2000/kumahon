package kumahon.desktop

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class DictionaryStoreTest {
    @TempDir lateinit var dir: File
    private lateinit var store: DictionaryStore

    @BeforeEach fun setUp() {
        assumeTrue(HoshiLoader.available(), "hoshidicts_jni.dll not built: run desktop\\native\\build.bat")
        HoshiLoader.install(File(System.getProperty("java.io.tmpdir"), "kumahon-native-test"))
        store = DictionaryStore(File(dir, "dictionaries"))
    }

    @AfterEach fun tearDown() {
        if (::store.isInitialized) store.close()
    }

    private fun zip(name: String) = File(dir, name).apply { writeBytes(DictionaryStoreTest::class.java.getResourceAsStream("/$name")!!.use { it.readBytes() }) }

    @Test fun importsListsAndDeinflects(): Unit {
        assertEquals("Tiny", store.import(zip("tiny-yomitan.zip")))
        assertEquals(listOf("Tiny"), store.list())
        val r = store.lookup("食べた").results.first()
        assertEquals("食べる", r.deinflected)
        assertEquals("見る", store.lookup("見られる").results.first().term.expression)
        assertTrue(store.lookup("zzz").results.isEmpty())
    }

    @Test fun answersThroughTheLookupPort(): Unit {
        store.import(zip("tiny-yomitan.zip"))
        val source: chimahon.lookup.LookupSource = store
        val answer = source.lookup("食べた")
        assertEquals("食べる", answer.results.first().deinflected)
        assertEquals(null, answer.error)
        assertTrue(source.lookup("zzz").results.isEmpty())
        assertTrue(source.loadMedia("食べた", answer.results).isEmpty())
    }

    @Test fun removeAndReimportLeaveNoLockedFile(): Unit {
        store.import(zip("tiny-yomitan.zip"))
        assertEquals(1, store.lookup("走った").results.size)
        store.remove("Tiny")
        assertTrue(store.list().isEmpty())
        assertTrue(!File(dir, "dictionaries/term/Tiny").exists())
        assertTrue(store.lookup("走った").results.isEmpty())
        store.import(zip("tiny-yomitan.zip"))
        assertEquals(1, store.lookup("走った").results.size)
        store.import(zip("tiny-yomitan.zip"))
        assertEquals(listOf("Tiny"), store.list())
        assertEquals(1, store.lookup("走った").results.size)
    }

    @Test fun orderDecidesWhichGlossaryComesFirst(): Unit {
        store.import(zip("tiny-yomitan.zip"))
        store.import(zip("tiny2-yomitan.zip"))
        assertEquals(listOf("Tiny", "Tiny2"), store.list())
        assertEquals(listOf("Tiny", "Tiny2"), store.lookup("食べる").results.first().term.glossaries.map { it.dictName })
        store.setOrder(listOf("Tiny2", "Tiny"))
        assertEquals(listOf("Tiny2", "Tiny"), store.list())
        assertEquals(listOf("Tiny2", "Tiny"), store.lookup("食べる").results.first().term.glossaries.map { it.dictName })
        val again = DictionaryStore(File(dir, "dictionaries"))
        try {
            assertEquals(listOf("Tiny2", "Tiny"), again.list())
        } finally {
            again.close()
        }
    }

    private fun zipTitled(title: String) = File(dir, "t-${title.hashCode()}.zip").apply {
        java.util.zip.ZipOutputStream(outputStream()).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("index.json"))
            z.write("""{"title":"$title","format":3,"revision":"1"}""".toByteArray())
            z.putNextEntry(java.util.zip.ZipEntry("term_bank_1.json"))
            z.write("""[["食べる","たべる","v1","v1",0,["to eat"],1,""]]""".toByteArray())
        }
    }

    @Test fun unsafeTitlesNeverLeaveTheRoot(): Unit {
        for (bad in listOf("..", ".", "...", " ")) {
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException::class.java) { store.import(zipTitled(bad)) }
        }
        assertEquals("a_b", store.import(zipTitled("a:b")))
        assertEquals(listOf("a_b"), store.list())
        assertEquals(1, store.lookup("食べる").results.size)
        assertTrue(File(dir, "dictionaries/term/a_b").isDirectory)
        assertTrue(dir.listFiles()!!.all { it.name.endsWith(".zip") || it.name == "dictionaries" })
    }

    @Test fun nonAsciiTitleImportsAndLooksUp(): Unit {
        val title = "辞書テスト㋕"
        assertEquals(title, store.import(zipTitled(title)))
        assertEquals(listOf(title), store.list())
        val hit = store.lookup("食べる").results.single()
        assertEquals(listOf(title), hit.term.glossaries.map { it.dictName })
        assertTrue(chimahon.HoshiDicts.probeEntryTypes(File(dir, "dictionaries/term/$title").absolutePath).sum() > 0)
        store.remove(title)
        assertTrue(store.list().isEmpty())
    }

    @Test fun brokenOrderFileFallsBackAndLeftoversAreIgnored(): Unit {
        store.import(zip("tiny-yomitan.zip"))
        File(dir, "dictionaries/order.json").writeText("{ not json")
        assertEquals(listOf("Tiny"), store.list())
        File(dir, "dictionaries/term/.Half.tmp").mkdirs()
        assertEquals(listOf("Tiny"), store.list())
        store.import(zip("tiny2-yomitan.zip"))
        assertTrue(!File(dir, "dictionaries/term/.Half.tmp").exists())
        assertEquals(setOf("Tiny", "Tiny2"), store.list().toSet())
    }
}
