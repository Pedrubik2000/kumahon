package kumahon.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class DictionaryStoreTest {
    @TempDir lateinit var dir: File

    private fun zip(name: String) = File(dir, name).apply { writeBytes(DictionaryStoreTest::class.java.getResourceAsStream("/$name")!!.use { it.readBytes() }) }

    @Test fun importsListsAndDeinflects(): Unit {
        val store = HdTest.store(dir)
        assertEquals("Tiny", store.import(zip("tiny-yomitan.zip")))
        assertEquals(listOf("Tiny"), store.list())
        val r = store.lookup("食べさせられなかった").results.first()
        assertEquals("食べる", r.deinflected)
        assertEquals("食べる", store.lookup("食べた").results.first().term.expression)
        assertTrue(store.lookup("zzz").results.isEmpty())
    }

    @Test fun answersThroughTheLookupPort(): Unit {
        val store = HdTest.store(dir)
        store.import(zip("tiny-yomitan.zip"))
        val source: chimahon.lookup.LookupSource = store
        val answer = source.lookup("食べた")
        assertEquals("食べる", answer.results.first().deinflected)
        assertEquals(null, answer.error)
        assertTrue(source.lookup("zzz").results.isEmpty())
        assertTrue(source.loadMedia("食べた", answer.results).isEmpty())
    }

    @Test fun removeAndReimportLeaveNoLockedFile(): Unit {
        val store = HdTest.store(dir)
        store.import(zip("tiny-yomitan.zip"))
        assertEquals(1, store.lookup("走った").results.size)
        store.remove("Tiny")
        assertTrue(store.list().isEmpty())
        assertTrue(!File(dir, "hachidori/dicts/Tiny").exists())
        assertTrue(store.lookup("走った").results.isEmpty())
        store.import(zip("tiny-yomitan.zip"))
        assertEquals(1, store.lookup("走った").results.size)
        store.import(zip("tiny-yomitan.zip"))
        assertEquals(listOf("Tiny"), store.list())
        assertEquals(1, store.lookup("走った").results.size)
    }

    @Test fun orderDecidesWhichGlossaryComesFirst(): Unit {
        val store = HdTest.store(dir)
        store.import(zip("tiny-yomitan.zip"))
        store.import(zip("tiny2-yomitan.zip"))
        assertEquals(listOf("Tiny", "Tiny2"), store.list())
        assertEquals(listOf("Tiny", "Tiny2"), store.lookup("食べる").results.first().term.glossaries.map { it.dictName })
        store.setOrder(listOf("Tiny2", "Tiny"))
        assertEquals(listOf("Tiny2", "Tiny"), store.list())
        assertEquals(listOf("Tiny2", "Tiny"), store.lookup("食べる").results.first().term.glossaries.map { it.dictName })
        assertTrue(File(dir, "hachidori/dicts/dictionaries.json").readText().indexOf("Tiny2") < File(dir, "hachidori/dicts/dictionaries.json").readText().indexOf("\"Tiny\""))
        store.setEnabled("Tiny2", false)
        assertEquals(listOf("Tiny"), store.lookup("食べる").results.first().term.glossaries.map { it.dictName })
    }

    @Test fun profileSwitchChangesTheLookupOrder(): Unit {
        val store = HdTest.store(dir)
        store.import(zip("tiny-yomitan.zip"))
        store.import(zip("tiny2-yomitan.zip"))
        store.createProfile("aaaaaaaaaaaa", "Other")
        store.setProfileState("aaaaaaaaaaaa", listOf("Tiny2", "Tiny"), emptySet())
        assertEquals(listOf("Tiny", "Tiny2"), store.lookup("食べる").results.first().term.glossaries.map { it.dictName })
        store.setActive("aaaaaaaaaaaa")
        assertEquals(listOf("Tiny2", "Tiny"), store.lookup("食べる").results.first().term.glossaries.map { it.dictName })
        store.setActive("main")
        assertEquals(listOf("Tiny", "Tiny2"), store.lookup("食べる").results.first().term.glossaries.map { it.dictName })
    }

    @Test fun theOldOrderFileMovesOnceIntoTheProfilesFile(): Unit {
        File(dir, "dictionaries").mkdirs()
        File(dir, "dictionaries/order.json").writeText("""{"active":"aaaaaaaaaaaa","dictionaryOrder":["B","A"],"disabled":["A"],"profiles":[{"id":"aaaaaaaaaaaa","name":"Novels","dictionaryOrder":["A"],"disabled":[]}]}""")
        val store = HdTest.store(dir)
        assertTrue(!File(dir, "dictionaries/order.json").exists())
        assertEquals(listOf("main" to "Main", "aaaaaaaaaaaa" to "Novels"), store.profiles())
        assertEquals("aaaaaaaaaaaa", store.activeId())
        assertEquals(listOf("B", "A"), store.entriesOf("main").map { it.name })
        assertEquals(listOf(true, false), store.entriesOf("main").map { it.enabled })
    }

    private fun richZip(): File = File(dir, "rich.zip").apply {
        java.util.zip.ZipOutputStream(outputStream()).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("index.json"))
            z.write("""{"title":"Rich","format":3,"revision":"1"}""".toByteArray())
            z.putNextEntry(java.util.zip.ZipEntry("term_bank_1.json"))
            z.write("""[["食べる","たべる","v1","v1",5,["to eat","to live on"],1,""]]""".toByteArray())
            z.putNextEntry(java.util.zip.ZipEntry("term_meta_bank_1.json"))
            z.write("""[["食べる","freq",{"value":321,"displayValue":"321"}],["食べる","pitch",{"reading":"たべる","pitches":[{"position":2}]}]]""".toByteArray())
        }
    }

    @Test fun frequencyAndPitchComeThroughTheParser(): Unit {
        val store = HdTest.store(dir)
        store.import(richZip())
        val t = store.lookup("食べさせられなかった").results.first()
        assertEquals("食べる", t.deinflected)
        assertEquals("たべる", t.term.reading)
        assertEquals(listOf("Rich"), t.term.glossaries.map { it.dictName })
        assertEquals(321, t.term.frequencies.single().frequencies.single().value)
        assertEquals(listOf(2), t.term.pitches.single().pitchPositions.toList())
        assertTrue(t.process.isNotEmpty())
    }

    @Test fun usesTheStoreThatAnswersAndStartsItsOwnOnlyWhenNothingDoes(): Unit {
        HdTest.native()
        val free = java.net.ServerSocket(0, 0, java.net.InetAddress.getLoopbackAddress()).use { it.localPort }
        assertTrue(!HdClient(free).alive())
        val c = HachidoriHost.client(File(dir, "own"), free, nativeDir = File(System.getProperty("java.io.tmpdir"), "kumahon-native-test"))
        assertTrue(c.alive())
        assertTrue(File(dir, "own/hachidori/dicts").isDirectory)
        assertTrue(HachidoriHost.client(File(dir, "other"), free).alive())
        assertTrue(!File(dir, "other/hachidori").exists())
    }
}
