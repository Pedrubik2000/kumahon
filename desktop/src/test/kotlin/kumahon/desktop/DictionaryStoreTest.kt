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

    private fun waitReady(h: EngineHost) {
        val latch = java.util.concurrent.CountDownLatch(1)
        h.whenReady { latch.countDown() }
        assertTrue(latch.await(20, java.util.concurrent.TimeUnit.SECONDS))
    }

    @Test fun usesTheStoreThatAnswersAndStartsItsOwnOnlyWhenNothingDoes(): Unit {
        HdTest.native()
        val free = java.net.ServerSocket(0, 0, java.net.InetAddress.getLoopbackAddress()).use { it.localPort }
        assertTrue(!HdClient(free).alive())
        val native = File(System.getProperty("java.io.tmpdir"), "kumahon-native-test")
        val own = HachidoriHost.start(File(dir, "own"), free, nativeDir = native)
        waitReady(own)
        assertTrue(own.engine!!.hosting)
        assertTrue(own.engine!!.client.alive())
        assertTrue(File(dir, "own/hachidori/dicts").isDirectory)
        val other = HachidoriHost.start(File(dir, "other"), free, nativeDir = native)
        waitReady(other)
        assertTrue(!other.engine!!.hosting)
        assertTrue(!File(dir, "other/hachidori").exists())
    }

    @Test fun whenAnotherAppHostsTheStoreIsNeverTouchedAndLookupsUseItAsItIs(): Unit {
        val store = HdTest.store(dir, HdTest.names("A", "B"), hosting = false)
        val listFile = File(dir, "hachidori/dicts/dictionaries.json")
        val before = listFile.readText()
        store.setOrder(listOf("B", "A"))
        store.setEnabled("A", false)
        assertEquals(listOf("B"), store.list())
        store.createProfile("aaaaaaaaaaaa", "Other")
        store.setActive("aaaaaaaaaaaa")
        assertEquals(before, listFile.readText())
        assertEquals(listOf("A", "B"), store.list())
        assertEquals(null, store.lookup("食べる").error)
        assertTrue(store.lookup("食べる").results.isEmpty())
        val refused = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException::class.java) { store.import(zip("tiny-yomitan.zip")) }
        assertEquals(DictionaryStore.NOT_HOSTING, refused.message)
        assertEquals(DictionaryStore.NOT_HOSTING, org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException::class.java) { store.remove("A") }.message)
        assertEquals(before, listFile.readText())
    }

    @Test fun anUnreachableEngineSaysSoInsteadOfMarkingEveryRowMissing(): Unit {
        val free = java.net.ServerSocket(0, 0, java.net.InetAddress.getLoopbackAddress()).use { it.localPort }
        val store = DictionaryStore(File(dir, "hachidori"), EngineHost.of(Engine(HdClient(free), true)))
        assertEquals(DictionaryStore.NOT_RUNNING, store.engineMessage())
        assertEquals(DictionaryStore.NOT_RUNNING, store.lookup("食べる").error)
        assertEquals(DictionaryStore.NOT_RUNNING, org.junit.jupiter.api.Assertions.assertThrows(EngineDown::class.java) { store.entries() }.message)
        val m = DictionariesModel(store, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)) { emptyList() }
        m.refresh()
        assertEquals(DictionaryStore.NOT_RUNNING, m.engine)
        assertTrue(m.entries.isEmpty())
        val none = DictionaryStore(File(dir, "hachidori2"), EngineHost.of(null))
        assertEquals(DictionaryStore.NOT_RUNNING, none.lookup("食べる").error)
    }

    @Test fun whileTheEngineStartsLookupsAndTheScreenSayStarting(): Unit {
        val gate = java.util.concurrent.CountDownLatch(1)
        val host = EngineHost.start({}) { gate.await(); throw IllegalStateException("never") }
        val store = DictionaryStore(File(dir, "hachidori"), host)
        assertEquals(DictionaryStore.STARTING, store.engineMessage())
        assertEquals(DictionaryStore.STARTING, store.lookup("食べる").error)
        val m = DictionariesModel(store, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)) { emptyList() }
        assertEquals(DictionaryStore.STARTING, m.engine)
        gate.countDown()
        waitReady(host)
        assertEquals(DictionaryStore.NOT_RUNNING, store.lookup("食べる").error)
    }

    @Test fun theMoveNoticeStaysUntilTheFirstImportAndOnlyTheOldTypeFoldersGo(): Unit {
        File(dir, "dictionaries/term/Old").mkdirs()
        File(dir, "dictionaries/pitch/Old").mkdirs()
        File(dir, "dictionaries/keep.txt").writeText("x")
        File(dir, "dictionaries/order.json").writeText("""{"dictionaryOrder":["Old"],"disabled":[]}""")
        val store = HdTest.store(dir)
        assertTrue(store.moved())
        assertTrue(!File(dir, "dictionaries/term").exists() && !File(dir, "dictionaries/pitch").exists())
        assertTrue(File(dir, "dictionaries/keep.txt").exists())
        store.import(zip("tiny-yomitan.zip"))
        assertTrue(!store.moved())
    }

    @Test fun aProbeThatGetsNoAnswerGivesUpInAboutTwoSeconds(): Unit {
        java.net.ServerSocket(0, 5, java.net.InetAddress.getLoopbackAddress()).use { silent ->
            val t = System.currentTimeMillis()
            assertTrue(!HdClient(silent.localPort).alive())
            assertTrue(System.currentTimeMillis() - t < 5000)
        }
    }

    @Test fun ifAnotherAppBindsThePortFirstWeBecomeItsClient(): Unit {
        HdTest.native()
        val native = File(System.getProperty("java.io.tmpdir"), "kumahon-native-test")
        val free = java.net.ServerSocket(0, 0, java.net.InetAddress.getLoopbackAddress()).use { it.localPort }
        val e = HachidoriHost.engineFor(free) {
            io.github.pedrubik2000.hachidori.PcStore(File(dir, "other/dicts"), HachidoriHost.dll(native)).serve(free)
            throw java.net.BindException("Address already in use")
        }
        assertTrue(!e.hosting)
        assertTrue(e.client.alive())
    }

    @Test fun aDownEngineIsProbedAgainOnTheNextLookup(): Unit {
        HdTest.native()
        val native = File(System.getProperty("java.io.tmpdir"), "kumahon-native-test")
        val free = java.net.ServerSocket(0, 0, java.net.InetAddress.getLoopbackAddress()).use { it.localPort }
        var tries = 0
        val host = EngineHost.start({}) {
            if (tries++ == 0) throw java.io.IOException("not yet")
            HachidoriHost.engineFor(free) { io.github.pedrubik2000.hachidori.PcStore(File(dir, "own/dicts"), HachidoriHost.dll(native)).serve(free) }
        }
        waitReady(host)
        val store = DictionaryStore(File(dir, "hachidori"), host)
        assertEquals(null, host.engine)
        assertEquals(DictionaryStore.NOT_RUNNING, store.lookup("食べる").error)
        val end = System.currentTimeMillis() + 20_000
        while (host.engine == null && System.currentTimeMillis() < end) Thread.sleep(50)
        assertTrue(host.engine!!.hosting)
        assertEquals(null, store.lookup("食べる").error)
    }

    @Test fun whenAnotherAppHostsTheScreenSaysSoAndOrderAndSwitchesAreFrozen(): Unit = kotlinx.coroutines.runBlocking {
        val store = HdTest.store(dir, HdTest.names("A", "B"), hosting = false)
        val m = DictionariesModel(store, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)) { emptyList() }
        m.refresh()
        assertTrue(m.shared)
        assertTrue(m.frozen)
        m.move(0, 1)
        m.toggle("A")
        assertEquals(listOf("A", "B"), m.entries.map { it.name })
        assertTrue(m.entries.all { it.enabled })
    }
}
