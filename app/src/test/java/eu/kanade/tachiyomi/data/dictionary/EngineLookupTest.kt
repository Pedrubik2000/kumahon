package eu.kanade.tachiyomi.data.dictionary

import android.os.ParcelFileDescriptor
import chimahon.DictionaryPaths
import chimahon.DictionaryRepository
import chimahon.LookupEngine
import chimahon.LookupResult2
import io.github.pedrubik2000.hachidori.DictionaryBackend
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class EngineLookupTest {
    private val lookupJson = """{"results":[{"matched":"食べさせられなかった","deinflected":"食べる","trace":[{"name":"causative","description":"d"}],"term":{"expression":"食べる","reading":"たべる","rules":"v1","score":5,"glossaries":[{"dictionary":"Rich","glossary":"[\"to eat\"]","definitionTags":"v1","termTags":""}],"frequencies":[{"dictionary":"Rich","frequencies":[{"value":321,"displayValue":"321"}]}],"pitches":[{"dictionary":"Rich","pitches":[{"position":2,"pattern":"","nasal":[],"devoice":[]}],"transcriptions":[]}]},"preprocessorSteps":0}],"dictionaryCount":3}"""

    private class Fake(val answers: MutableMap<String, String> = mutableMapOf(), var rows: JSONObject? = null) : DictionaryBackend {
        val calls = mutableListOf<String>()
        var applied = 0
        val adds = mutableListOf<String>()
        override fun call(fn: String, args: String): String {
            calls += fn
            if (fn == "hdw_add_dict") adds += args
            return answers[fn] ?: when (fn) {
                "hdw_init_storage", "hdw_language_load", "hdw_add_dict" -> "1"
                else -> "0"
            }
        }
        val fsCalls = mutableListOf<String>()
        override fun fs(op: String, a: String, b: String, c: String): String { fsCalls += "$op $a"; return "ok:" }
        override fun openStream(path: String, write: Boolean): ParcelFileDescriptor = throw UnsupportedOperationException()
        var stateCalls = 0
        override fun state(stored: JSONObject?): JSONObject? { stateCalls++; return rows }
        var lastApplied: JSONObject? = null
        override fun apply(state: JSONObject): JSONObject? = state.also { applied++; lastApplied = it }
        override fun clearVisible() = true
    }

    private val pack = { "lang" to "transforms" }

    private fun rows() = JSONObject().put("dictionaries", org.json.JSONArray()
        .put(JSONObject().put("path", "/dicts/B").put("title", "B").put("enabled", true).put("termCount", 4).put("frequencyCount", 2))
        .put(JSONObject().put("path", "/dicts/A").put("title", "A").put("enabled", false).put("termCount", 1))
        .put(JSONObject().put("path", "/dicts/C").put("title", "C").put("enabled", true).put("pitchCount", 3)))

    @Test
    fun `a canned hdw_lookup reply becomes the lookup result the popup draws`() {
        val b = Fake(mutableMapOf("hdw_lookup" to lookupJson, "hdw_styles" to """[{"dictionary":"Rich","styles":".a{}"}]"""))
        val r = EngineLookup(b, hosting = false, pack).lookup("食べさせられなかった", "")
        assertNull(r.error)
        val hit = r.results.single()
        assertEquals("食べる", hit.deinflected)
        assertEquals("たべる", hit.term.reading)
        assertEquals("Rich", hit.term.glossaries.single().dictName)
        assertEquals(321, hit.term.frequencies.single().frequencies.single().value)
        assertEquals(listOf(2), hit.term.pitches.single().pitchPositions.toList())
        assertEquals(".a{}", r.styles.single().styles)
    }

    @Test
    fun `when kumapie owns the store the engine is never configured and only lookups go out`() {
        val b = Fake(mutableMapOf("hdw_lookup" to lookupJson, "hdw_styles" to "[]"), rows())
        val e = EngineLookup(b, hosting = false, pack)
        e.lookup("a", "ja")
        e.lookup("b", "")
        assertEquals(listOf("hdw_lookup", "hdw_styles", "hdw_lookup", "hdw_styles"), b.calls)
        assertEquals(0, b.applied)
    }

    @Test
    fun `a store with no dictionaries loaded says so and a native error is passed on`() {
        val none = EngineLookup(Fake(mutableMapOf("hdw_lookup" to """{"results":[],"dictionaryCount":0}""")), false, pack).lookup("a", "")
        assertEquals(EngineLookup.NONE_LOADED, none.error)
        val down = EngineLookup(Fake(mutableMapOf("hdw_lookup" to "!native-error:store provider not found")), false, pack).lookup("a", "")
        assertEquals("store provider not found", down.error)
    }

    @Test
    fun `when kumahon owns the store it starts the engine once and loads the enabled dictionaries in list order`() {
        val b = Fake(mutableMapOf("hdw_lookup" to lookupJson, "hdw_styles" to "[]"), rows())
        val e = EngineLookup(b, hosting = true, pack)
        e.lookup("a", "")
        assertEquals(listOf("hdw_init_storage", "hdw_language_load", "hdw_remove_dict", "hdw_remove_dict", "hdw_remove_dict"), b.calls.take(5))
        assertEquals(listOf("""["/dicts/B","0","0","0"]""", """["/dicts/B","1","0","0"]""", """["/dicts/C","2","0","0"]"""), b.adds)
        e.lookup("b", "")
        assertEquals(3, b.adds.size)
        assertEquals(1, b.calls.count { it == "hdw_init_storage" })
        e.invalidate()
        e.lookup("c", "")
        assertEquals(6, b.adds.size)
    }

    @Test
    fun `media bytes come from one hdw_media_bytes call and reach the repository's data uris`() {
        val b = Fake(mutableMapOf("hdw_media_bytes" to "\u0001\u0002\u00ff"))
        val e = EngineLookup(b, hosting = false, pack)
        assertEquals(listOf<Byte>(1, 2, -1), e.mediaFile("Rich", "a.png")!!.toList())
        assertEquals(listOf("hdw_media_bytes"), b.calls)
        assertNull(EngineLookup(Fake(mutableMapOf("hdw_media_bytes" to "")), false, pack).mediaFile("Rich", "a.png"))
        val repo = DictionaryRepository(null)
        repo.engine = object : LookupEngine {
            override fun lookup(query: String, languageCode: String) = LookupResult2(emptyList(), emptyList(), emptyMap(), "from engine")
            override fun mediaFile(dictName: String, path: String) = e.mediaFile(dictName, path)
            override fun kanji(character: String): chimahon.KanjiResult? = null
        }
        assertEquals("from engine", repo.lookup("x", DictionaryPaths()).error)
        val withImage = chimahon.LookupResult(
            "m", "m", emptyArray(),
            chimahon.TermResult("m", "", "", arrayOf(chimahon.GlossaryEntry("Rich", """{"tag":"img","path":"a.png"}""", "", "")), emptyArray(), emptyArray()), 0,
        )
        assertEquals(setOf("Rich\u0000a.png"), repo.loadMediaAsync("m", listOf(withImage)).keys)
    }

    @Test
    fun `the store belongs to kumapie when it is installed and to kumahon when it is not`() {
        assertEquals(HachidoriStores.Owner.KUMAPIE, HachidoriStores.owner(true))
        assertEquals(HachidoriStores.Owner.OWN, HachidoriStores.owner(false))
        assertTrue(HachidoriStores.readOnly(HachidoriStores.Owner.KUMAPIE))
        assertFalse(HachidoriStores.readOnly(HachidoriStores.Owner.OWN))
        assertEquals(File("f/hachidori"), HachidoriStores.ownDir(File("f")))
        assertEquals(File("f/dictionaries"), HachidoriStores.oldDir(File("f")))
    }

    @Test
    fun `the free space button shows only when kumapie owns the store and the old folder has files`(@TempDir dir: File) {
        val old = File(dir, "dictionaries/term/X").apply { mkdirs() }
        File(old, "a.bin").writeBytes(ByteArray(1000))
        File(old, "b.bin").writeBytes(ByteArray(500))
        val bytes = HachidoriStores.bytes(HachidoriStores.oldDir(dir))
        assertEquals(1500L, bytes)
        assertTrue(HachidoriStores.canFreeOld(HachidoriStores.Owner.KUMAPIE, bytes))
        assertFalse(HachidoriStores.canFreeOld(HachidoriStores.Owner.OWN, bytes))
        assertFalse(HachidoriStores.canFreeOld(HachidoriStores.Owner.KUMAPIE, 0))
        assertEquals(0L, HachidoriStores.bytes(File(dir, "missing")))
        assertNotNull(old)
    }

    private val kanjiJson = """{"character":"食","entries":[{"dictionary":"KANJIDIC","onyomi":"ショク","kunyomi":"た.べる","tags":"jouyou","definitions":["eat","food"],"stats":[{"name":"strokes","value":"9"}]}],"frequencies":[]}"""

    @Test
    fun `a kanji reply becomes the kanji result and an unknown one becomes null`() {
        val e = EngineLookup(Fake(mutableMapOf("hdw_kanji" to kanjiJson)), hosting = false, pack)
        val k = e.kanji("食")!!
        assertEquals("食", k.character)
        assertEquals("KANJIDIC", k.entries.single().dictName)
        assertEquals(listOf("eat", "food"), k.entries.single().definitions.toList())
        assertEquals(mapOf("strokes" to "9"), k.entries.single().stats)
        assertNull(EngineLookup(Fake(mutableMapOf("hdw_kanji" to """{"character":"","entries":[],"frequencies":[]}""")), false, pack).kanji("x"))
    }

    @Test
    fun `character entries go first, join a matching word's entry and the popup path asks the engine`() {
        fun r(word: String, dict: String) = chimahon.LookupResult(
            "m", word, emptyArray(),
            chimahon.TermResult(word, "r", "", arrayOf(chimahon.GlossaryEntry(dict, "[]", "", "")), emptyArray(), emptyArray()), 0,
        )
        val merged = DictionaryRepository.mergeChars(listOf(r("A", "Chars"), r("Z", "Chars")), listOf(r("B", "Main"), r("A", "Main")))
        assertEquals(listOf("Z", "B", "A"), merged.map { it.term.expression })
        assertEquals(listOf("Chars", "Main"), merged.last().term.glossaries.map { it.dictName })
        val repo = DictionaryRepository(null)
        repo.engine = EngineLookup(Fake(mutableMapOf("hdw_lookup" to lookupJson, "hdw_styles" to "[]")), false, pack)
        assertEquals("食べる", repo.plainLookup("x").single().term.expression)
        assertEquals("食べる", repo.lookup("x", DictionaryPaths()).results.single().term.expression)
    }

    @Test
    fun `the active profile's order and on-off drive dictionaries json when kumahon owns the store`() {
        val b = Fake(mutableMapOf("hdw_lookup" to lookupJson, "hdw_styles" to "[]"), rows())
        EngineLookup(b, hosting = true, pack, { listOf("C", "B", "A") to setOf("C", "B") }).lookup("a", "")
        assertEquals(1, b.applied)
        assertEquals(listOf("""["/dicts/C","2","0","0"]""", """["/dicts/B","0","0","0"]""", """["/dicts/B","1","0","0"]"""), b.adds)
        val same = Projection.next(listOf(JSONObject().put("path", "/dicts/B").put("enabled", true)), listOf("B"), emptySet())
        assertNull(same)
        val none = Projection.next(listOf(JSONObject().put("path", "/dicts/B").put("enabled", true)), listOf("B"), setOf("X"))
        assertNull(none)
        val flipped = Projection.next(listOf(JSONObject().put("path", "/dicts/B").put("enabled", true), JSONObject().put("path", "/dicts/C").put("enabled", true)), emptyList(), setOf("C"))!!
        assertEquals(listOf(false, true), flipped.map { it.getBoolean("enabled") })
    }

    @Test
    fun `the update check reads a flat Hachidori folder and skips hidden ones`(@TempDir dir: File) {
        File(dir, "Jitendex").mkdirs()
        File(dir, ".stage").mkdirs()
        File(dir, "dictionaries.json").writeText("[]")
        assertEquals(listOf("Jitendex"), chimahon.dictionary.checkDictionaryUpdates(dir, flat = true).map { it.dictName })
        assertEquals(emptyList<String>(), chimahon.dictionary.checkDictionaryUpdates(dir).map { it.dictName })
    }

    @Test
    fun `a lookup that changes nothing asks the store nothing`() {
        val b = Fake(mutableMapOf("hdw_lookup" to lookupJson, "hdw_styles" to "[]"), rows())
        val e = EngineLookup(b, hosting = true, pack, { listOf("B") to emptySet() })
        e.lookup("a", "")
        val after = b.stateCalls
        e.lookup("b", "")
        e.lookup("c", "")
        assertEquals(after, b.stateCalls)
    }

    @Test
    fun `an exclusive step takes every dictionary out of the engine first and loads again after`() {
        val b = Fake(mutableMapOf("hdw_lookup" to lookupJson, "hdw_styles" to "[]"), rows())
        val e = EngineLookup(b, hosting = true, pack)
        e.lookup("a", "")
        val adds = b.adds.size
        b.calls.clear()
        e.exclusive { b.calls.add("step") }
        assertEquals(listOf("hdw_remove_dict", "hdw_remove_dict", "hdw_remove_dict", "step"), b.calls)
        e.lookup("b", "")
        assertEquals(adds * 2, b.adds.size)
    }

    @Test
    fun `deleting a dictionary removes it from the engine, the list and the disk`() {
        val b = Fake(rows = rows())
        EngineImport.remove(b, "B")
        assertEquals(listOf("hdw_remove_dict"), b.calls)
        assertEquals(listOf("/dicts/A", "/dicts/C"), (0 until b.lastApplied!!.getJSONArray("dictionaries").length()).map { b.lastApplied!!.getJSONArray("dictionaries").getJSONObject(it).getString("path") })
        assertTrue(b.fsCalls.any { it == "unlink /dicts/B" })
    }

    @Test
    fun `an import reports the folder the engine used, which can differ from the title`() {
        val b = Fake(mutableMapOf("hdw_import" to """{"success":true,"title":"Jitendex [2026]","termCount":1}"""), JSONObject().put("dictionaries", org.json.JSONArray().put(JSONObject().put("path", "/dicts/Jitendex _2026_").put("title", "Jitendex [2026]"))))
        val zip = File.createTempFile("dict", ".zip").apply { writeBytes(byteArrayOf(1, 2, 3)); deleteOnExit() }
        val report = EngineImport.import(b, zip)
        assertEquals("Jitendex _2026_", report.getString("folder"))
        assertEquals("Jitendex [2026]", report.getString("title"))
    }

    @Test
    fun `prefetch does no lookups when an engine is set`() {
        val repo = DictionaryRepository(null)
        repo.engine = EngineLookup(Fake(mutableMapOf("hdw_lookup" to lookupJson, "hdw_styles" to "[]")), false, pack)
        assertEquals(0, repo.prefetch(listOf("a", "b"), DictionaryPaths(), "", { false }))
    }

    @Test
    fun `the owner is looked up once until a package changes and the free label tells the real size`() {
        var probes = 0
        val c = HachidoriStores.OwnerCache { probes++; true }
        assertTrue(c.get())
        assertTrue(c.get())
        assertEquals(1, probes)
        c.invalidate()
        c.get()
        assertEquals(2, probes)
        assertEquals("Free 1.9 GB (old dictionaries)", HachidoriStores.freeLabel(1_900_000_000))
        assertEquals("Free 120 MB (old dictionaries)", HachidoriStores.freeLabel(120_000_000))
    }

    private fun oldDictionary(old: File, type: String, name: String, title: String = name) {
        val d = File(old, "$type/$name").apply { mkdirs() }
        File(d, "index.json").writeText("""{"title":"$title","revision":"r1","sourceLanguage":"ja","counts":{"terms":{"total":7}}}""")
        File(d, "blobs.bin").writeBytes(ByteArray(10))
    }

    @Test
    fun `the old type folders move into the new store once, keep the profile order and on-off, and survive a kill`(@TempDir dir: File) {
        val old = File(dir, "dictionaries")
        val own = File(dir, "hachidori")
        oldDictionary(old, "term", "Jitendex")
        oldDictionary(old, "frequency", "Jitendex")
        oldDictionary(old, "frequency", "VN Freq")
        oldDictionary(old, "term", "OddDir", "Odd/Title")
        assertEquals(3, OldDictionaries.migrate(old, own, listOf("VN Freq", "Jitendex"), setOf("Jitendex", "Odd/Title")))
        assertTrue(File(own, "Jitendex/blobs.bin").isFile)
        assertFalse(File(old, "term/Jitendex").exists() || File(old, "frequency/Jitendex").exists())
        assertTrue(File(own, "Odd_Title #" + OldDictionaries.folderName("Odd/Title").substringAfter("#")).isDirectory)
        val rows = org.json.JSONArray(File(own, "dictionaries.json").readText())
        assertEquals(listOf("VN Freq", "Jitendex"), (0 until 2).map { rows.getJSONObject(it).getString("folder") })
        assertEquals(listOf(false, true), (0 until 2).map { rows.getJSONObject(it).getBoolean("enabled") })
        assertTrue(rows.getJSONObject(1).getLong("terms") > 0 && rows.getJSONObject(1).getLong("freq") > 0)
        assertTrue(File(own, OldDictionaries.MARKER).exists())
        assertEquals(0, OldDictionaries.migrate(old, own, emptyList(), emptySet()))
    }

    @Test
    fun `a migration killed after a move is finished by the next start`(@TempDir dir: File) {
        val old = File(dir, "dictionaries")
        val own = File(dir, "hachidori")
        File(own, ".migrate-Half").apply { mkdirs() }
        File(own, ".migrate-Half/index.json").writeText("""{"title":"Half","counts":{"terms":{"total":2}}}""")
        oldDictionary(old, "term", "Whole")
        OldDictionaries.migrate(old, own, emptyList(), emptySet())
        assertTrue(File(own, "Half/index.json").isFile)
        assertFalse(File(own, ".migrate-Half").exists())
        val folders = org.json.JSONArray(File(own, "dictionaries.json").readText()).let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("folder") }.toSet() }
        assertEquals(setOf("Half", "Whole"), folders)
    }

    @Test
    fun `a copy killed halfway is thrown away while the old source is still there`(@TempDir dir: File) {
        val old = File(dir, "dictionaries")
        val own = File(dir, "hachidori")
        oldDictionary(old, "term", "Jitendex")
        File(own, ".migrate-Jitendex").apply { mkdirs() }
        File(own, ".migrate-Jitendex/index.json").writeText("""{"title":"Jitendex"}""")
        OldDictionaries.migrate(old, own, emptyList(), emptySet())
        assertTrue(File(own, "Jitendex/blobs.bin").isFile)
        assertEquals(10L, File(own, "Jitendex/blobs.bin").length())
        assertFalse(File(old, "term/Jitendex").exists())
    }

    @Test
    fun `two old dictionaries with one title both survive`(@TempDir dir: File) {
        val old = File(dir, "dictionaries")
        val own = File(dir, "hachidori")
        oldDictionary(old, "term", "FirstDir", "Same Title")
        oldDictionary(old, "term", "SecondDir", "Same Title")
        File(old, "term/SecondDir/blobs.bin").writeBytes(ByteArray(99))
        assertEquals(2, OldDictionaries.migrate(old, own, emptyList(), emptySet()))
        val sizes = own.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }!!.map { File(it, "blobs.bin").length() }.sorted()
        assertEquals(listOf(10L, 99L), sizes)
        assertEquals(2, org.json.JSONArray(File(own, "dictionaries.json").readText()).length())
    }

    @Test
    fun `a lookup during an update gets the updating message instead of waiting`() {
        val b = Fake(mutableMapOf("hdw_lookup" to lookupJson, "hdw_styles" to "[]"), rows())
        val e = EngineLookup(b, hosting = true, pack, waitMs = 50)
        val inside = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val t = Thread { e.exclusive { inside.countDown(); release.await() } }.also { it.start() }
        inside.await()
        assertEquals(EngineLookup.UPDATING, e.lookup("a", "").error)
        assertNull(e.kanji("x"))
        release.countDown()
        t.join()
        assertNull(e.lookup("a", "").error)
    }

    @Test
    fun `a failed delete leaves the profile alone and a good one forgets the dictionary`() {
        var edits = 0
        val profile = chimahon.anki.AnkiProfile(id = "p", name = "n", dictionaryOrder = listOf("A", "B"), enabledDictionaries = setOf("A", "B"))
        runCatching { HachidoriStores.deleteWith({ error("store busy") }, { edits++ }, "A") }
        assertEquals(0, edits)
        HachidoriStores.deleteWith({}, { edits++ }, "A")
        assertEquals(1, edits)
        val after = HachidoriStores.forget(profile, "A")
        assertEquals(listOf("B"), after.dictionaryOrder)
        assertEquals(setOf("B"), after.enabledDictionaries)
    }

    @Test
    fun `a complete stage wins over a half-deleted old folder`(@TempDir dir: File) {
        val old = File(dir, "dictionaries")
        val own = File(dir, "hachidori")
        oldDictionary(old, "term", "Jitendex")
        File(old, "term/Jitendex/blobs.bin").delete()
        File(own, ".migrate-Jitendex").mkdirs()
        File(own, ".migrate-Jitendex/index.json").writeText("""{"title":"Jitendex"}""")
        File(own, ".migrate-Jitendex/blobs.bin").writeBytes(ByteArray(10))
        File(own, ".migrate-Jitendex/.kumahon-from").writeText("Jitendex")
        OldDictionaries.migrate(old, own, emptyList(), emptySet())
        assertEquals(10L, File(own, "Jitendex/blobs.bin").length())
        assertFalse(File(old, "term/Jitendex").exists())
        assertEquals(1, org.json.JSONArray(File(own, "dictionaries.json").readText()).length())
    }

    @Test
    fun `a character entry from the store keeps its face image through the media call`() {
        val glossary = org.json.JSONArray().put(JSONObject().put("tag", "img").put("path", "faces/frieren.jpg")).toString()
        val term = JSONObject().put("expression", "x").put("reading", "").put("rules", "").put("score", 0)
            .put("glossaries", org.json.JSONArray().put(JSONObject().put("dictionary", "Frieren · characters").put("glossary", glossary).put("definitionTags", "").put("termTags", "")))
            .put("frequencies", org.json.JSONArray()).put("pitches", org.json.JSONArray())
        val json = JSONObject().put("dictionaryCount", 1).put("results", org.json.JSONArray().put(JSONObject().put("matched", "x").put("deinflected", "x").put("trace", org.json.JSONArray()).put("term", term).put("preprocessorSteps", 0))).toString()
        val b = Fake(mutableMapOf("hdw_lookup" to json, "hdw_styles" to "[]", "hdw_media_bytes" to "JPG"))
        val repo = DictionaryRepository(null)
        repo.engine = EngineLookup(b, hosting = false, pack)
        val result = repo.lookup("x", DictionaryPaths())
        assertEquals("Frieren · characters", result.results.single().term.glossaries.single().dictName)
        val media = repo.loadMediaAsync("x", result.results)
        assertTrue(media.keys.contains("Frieren · characters" + 0.toChar() + "faces/frieren.jpg"))
        assertEquals(listOf("hdw_lookup", "hdw_styles", "hdw_media_bytes"), b.calls)
    }
}
