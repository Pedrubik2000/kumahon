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
        val until = System.currentTimeMillis() + 20_000
        while (!h.ready && System.currentTimeMillis() < until) Thread.sleep(20)
        assertTrue(h.ready)
    }

    @Test fun usesTheStoreThatAnswersAndStartsItsOwnOnlyWhenNothingDoes(): Unit {
        HdTest.native()
        val free = java.net.ServerSocket(0, 0, java.net.InetAddress.getLoopbackAddress()).use { it.localPort }
        assertTrue(!HdClient(free).alive())
        val native = File(System.getProperty("java.io.tmpdir"), "kumahon-native-test")
        val own = HachidoriHost.start(File(dir, "own"), free, nativeDir = native, dicts = File(dir, "own/dicts"))
        waitReady(own)
        assertTrue(own.engine!!.hosting)
        assertTrue(own.engine!!.client.alive())
        assertTrue(File(dir, "own/dicts").isDirectory)
        val other = HachidoriHost.start(File(dir, "other"), free, nativeDir = native, dicts = File(dir, "other/dicts"))
        waitReady(other)
        assertTrue(!other.engine!!.hosting)
        assertTrue(!File(dir, "other/dicts").exists())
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

    @Test fun anOlderStoreWithoutPingStillCountsAsUp(): Unit {
        val old = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0), 0)
        old.createContext("/hd/call") { x -> x.sendResponseHeaders(400, -1); x.close() }
        old.start()
        try {
            assertTrue(HdClient(old.address.port).alive())
        } finally {
            old.stop(0)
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

    @Test fun theSharedListIsNotTouchedByLookupsOrProfileSwitchesAndTheProfileDecidesWhatIsAsked(): Unit {
        val store = HdTest.store(dir)
        store.import(zip("tiny-yomitan.zip"))
        store.import(zip("tiny2-yomitan.zip"))
        val list = File(dir, "hachidori/dicts/dictionaries.json")
        store.createProfile("aaaaaaaaaaaa", "Only Tiny2")
        store.setProfileState("aaaaaaaaaaaa", listOf("Tiny2", "Tiny"), setOf("Tiny"))
        val before = list.readText()
        assertEquals(listOf("Tiny", "Tiny2"), store.lookup("食べる").results.first().term.glossaries.map { it.dictName })
        store.setActive("aaaaaaaaaaaa")
        assertEquals(listOf("Tiny2"), store.lookup("食べる").results.first().term.glossaries.map { it.dictName })
        store.setActive("main")
        assertEquals(before, list.readText())
    }

    @Test fun importRemoveSetEnabledAndSetOrderGoThroughTheStoresOwnCalls(): Unit {
        HdTest.native()
        val dicts = File(dir, "hachidori/dicts")
        val server = io.github.pedrubik2000.hachidori.PcStore(dicts, HachidoriHost.dll(File(System.getProperty("java.io.tmpdir"), "kumahon-native-test")), languages = HachidoriHost.languages(File(System.getProperty("java.io.tmpdir"), "kumahon-native-test"))).serve(0)
        val c = HdClient(server.address.port)
        val one = c.import(zip("tiny-yomitan.zip").absolutePath)
        assertEquals("Tiny", one.getString("folder"))
        val two = c.import(zip("tiny2-yomitan.zip").absolutePath)
        assertEquals("Tiny2", two.getString("folder"))
        assertTrue(c.setOrder(listOf("Tiny2", "Tiny")))
        assertTrue(c.setEnabled("Tiny", false))
        val rows = c.list()
        assertEquals(listOf("Tiny2", "Tiny"), (0 until rows.length()).map { rows.getJSONObject(it).getString("folder") })
        assertEquals(listOf(true, false), (0 until rows.length()).map { rows.getJSONObject(it).getBoolean("enabled") })
        assertTrue(c.remove("Tiny"))
        assertTrue(!File(dicts, "Tiny").exists())
        assertEquals(1, c.list().length())
    }

    @Test fun mediaIsOnePostAndAMissingOneIsNull(): Unit {
        val seen = mutableListOf<String>()
        val http = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0), 0)
        http.createContext("/hd/media") { x ->
            val body = String(x.requestBody.readBytes(), Charsets.UTF_8)
            seen += body
            val ok = body.contains("a.png")
            val bytes = if (ok) byteArrayOf(1, 2, -1) else ByteArray(0)
            x.sendResponseHeaders(if (ok) 200 else 404, if (ok) bytes.size.toLong() else -1)
            x.responseBody.use { it.write(bytes) }
        }
        http.start()
        try {
            val c = HdClient(http.address.port)
            assertEquals(listOf<Byte>(1, 2, -1), c.media("Rich", "a.png")!!.toList())
            assertEquals(null, c.media("Rich", "b.png"))
            assertEquals(2, seen.size)
            assertTrue(seen[0].contains("Rich") && seen[0].contains("a.png"))
        } finally { http.stop(0) }
    }

    private fun oldDict(old: File, name: String, bytes: Int = 10) {
        File(old, name).mkdirs()
        File(old, "$name/index.json").writeText("""{"title":"$name"}""")
        File(old, "$name/blobs.bin").writeBytes(ByteArray(bytes))
    }

    @Test fun oldDictionariesMoveIntoTheSharedFolderOnceWhenItHasNone(): Unit {
        val old = File(dir, "old")
        val new = File(dir, "new")
        oldDict(old, "Jitendex")
        File(old, "dictionaries.json").writeText("""[{"folder":"Jitendex","title":"Jitendex","enabled":true,"terms":5}]""")
        assertEquals(1, DictMigration.migrate(old, new))
        assertEquals(10L, File(new, "Jitendex/blobs.bin").length())
        assertTrue(!File(old, "Jitendex").exists())
        assertTrue(File(new, "dictionaries.json").readText().contains("Jitendex"))
        assertTrue(!File(new, ".kumahon-migrating").exists())
        assertEquals(0, DictMigration.migrate(old, new))
    }

    @Test fun whenTheSharedFolderHasDictionariesOursAreLeftAndTheScreenSaysWhere(): Unit {
        val old = File(dir, "hachidori/dicts")
        val new = File(dir, "shared")
        oldDict(old, "Mine")
        oldDict(new, "Theirs")
        File(new, "dictionaries.json").writeText("""[{"folder":"Theirs","title":"Theirs"}]""")
        assertEquals(0, DictMigration.migrate(old, new))
        assertTrue(File(old, "Mine/blobs.bin").isFile)
        val store = HdTest.store(File(dir, "x"))
        val withOld = DictionaryStore(File(dir, "hachidori"), EngineHost.of(null), null, old)
        assertEquals("Old dictionaries in " + old.path + ": add them again.", withOld.oldNotice())
        assertEquals(null, store.oldNotice())
    }

    @Test fun aKilledMigrationFinishesWithTheCompleteStageAndNeverTheHalfDeletedSource(): Unit {
        val old = File(dir, "old")
        val new = File(dir, "new")
        oldDict(old, "Jitendex")
        File(old, "Jitendex/blobs.bin").delete()
        File(new, ".migrate-Jitendex").mkdirs()
        File(new, ".migrate-Jitendex/index.json").writeText("""{"title":"Jitendex"}""")
        File(new, ".migrate-Jitendex/blobs.bin").writeBytes(ByteArray(10))
        File(new, ".migrate-Jitendex/.kumahon-from").writeText("Jitendex")
        File(new, ".kumahon-migrating").writeText("1")
        DictMigration.migrate(old, new)
        assertEquals(10L, File(new, "Jitendex/blobs.bin").length())
        assertTrue(!File(old, "Jitendex").exists())
    }

    @Test fun theStoreIsHostedInKumapiesFolder(): Unit {
        assertTrue(io.github.pedrubik2000.hachidori.PcStore.defaultDir().path.replace(File.separatorChar, '/').endsWith("kumapie/dictionaries"))
        assertTrue(HachidoriHost.storeFor(io.github.pedrubik2000.hachidori.PcStore.defaultDir()).path.replace(File.separatorChar, '/').endsWith("kumapie/files/yomitan"))
        assertEquals(dir, HachidoriHost.storeFor(dir))
    }

    @Test fun reorderAndSwitchesWriteOnlyOurProfilesAndNeverTheSharedList(): Unit {
        val store = HdTest.store(dir, HdTest.names("A", "B"))
        val list = File(dir, "hachidori/dicts/dictionaries.json")
        val before = list.readText()
        store.setOrder(listOf("B", "A"))
        store.setEnabled("A", false)
        assertEquals(before, list.readText())
        assertEquals(listOf("B"), store.list())
        assertTrue(File(dir, "hachidori/profiles.json").readText().contains("\"B\""))
    }

    @Test fun aFailingMigrationDoesNotStopTheStoreAndRunsOnlyOncePerStart(): Unit {
        HdTest.native()
        val native = File(System.getProperty("java.io.tmpdir"), "kumahon-native-test")
        val free = java.net.ServerSocket(0, 0, java.net.InetAddress.getLoopbackAddress()).use { it.localPort }
        val data = File(dir, "data")
        File(data, "hachidori/dicts/Jit").mkdirs()
        File(data, "hachidori/dicts/Jit/index.json").writeText("{}")
        val shared = File(dir, "shared").apply { writeText("a file where the folder should be") }
        val logs = mutableListOf<String>()
        val host = HachidoriHost.start(data, free, { logs += it }, native, shared)
        val end = System.currentTimeMillis() + 20_000
        while (!host.ready && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue(logs.any { it.startsWith("dictionary move") })
        assertEquals(1, logs.count { it.startsWith("dictionary move") })
    }

    @Test fun theLanguagePackIsRewrittenWhenOnlyItsContentDiffers(): Unit {
        val root = HachidoriHost.languages(dir)
        val f = File(root, "ja/language.json")
        val good = f.readBytes()
        val flipped = good.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        f.writeBytes(flipped)
        assertEquals(good.size, flipped.size)
        HachidoriHost.languages(dir)
        assertTrue(f.readBytes().contentEquals(good))
        assertTrue(root.walkTopDown().none { it.name.endsWith(".part") })
    }

    @Test fun popupImagesComeFromTheStoresMediaCallAsDataUris(): Unit {
        val http = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0), 0)
        http.createContext("/hd/media") { x ->
            val ok = String(x.requestBody.readBytes(), Charsets.UTF_8).contains("a.png")
            x.sendResponseHeaders(if (ok) 200 else 404, if (ok) 3L else -1L)
            x.responseBody.use { if (ok) it.write(byteArrayOf(1, 2, 3)) }
        }
        http.start()
        try {
            val store = DictionaryStore(File(dir, "hachidori"), EngineHost.of(Engine(HdClient(http.address.port), false)))
            fun r(glossary: String) = chimahon.LookupResult("m", "m", emptyArray(), chimahon.TermResult("m", "", "", arrayOf(chimahon.GlossaryEntry("Rich", glossary, "", "")), emptyArray(), emptyArray()), 0)
            val uris = store.loadMedia("m", listOf(r("""{"tag":"img","path":"a.png"}"""), r("""{"tag":"img","path":"gone.png"}"""), r("""["plain"]""")))
            assertEquals(setOf("Rich" + 0.toChar() + "a.png"), uris.keys)
            assertEquals("data:image/png;base64,AQID", uris.values.single())
        } finally { http.stop(0) }
    }
}
