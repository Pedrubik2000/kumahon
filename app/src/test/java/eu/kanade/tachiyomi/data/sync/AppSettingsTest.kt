package eu.kanade.tachiyomi.data.sync

import chimahon.anki.AnkiProfile
import chimahon.settings.DictOrder
import chimahon.settings.DictProfiles
import eu.kanade.tachiyomi.data.track.anilist.dto.AL_YEAR_MS
import eu.kanade.tachiyomi.data.track.anilist.dto.aloAuthOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class AppSettingsTest {
    @Test
    fun `a received anilist token becomes an oauth that expires in a year`() {
        val a = aloAuthOf("tok", 1_000L)
        assertEquals("tok", a.accessToken)
        assertEquals("Bearer", a.tokenType)
        assertEquals(1_000L + 31_536_000_000L, a.expires)
        assertEquals(AL_YEAR_MS, a.expiresIn)
    }

    @Test
    fun `the anki profile fields leave and come back as they were`() {
        val p = AnkiProfile(id = "1", name = "n", ankiDeck = "Mining::日本語", ankiModel = "Lapis", ankiFieldMap = """{"a":"{b}"}""", ankiTags = "kumahon x",
            ankiDupCheck = false, ankiDupScope = "collection", ankiDupAction = "allow", ankiEnabled = true, ankiCropMode = "wide")
        val out = AppSettings.ankiOf(p)
        assertEquals(7, out.size)
        val other = AnkiProfile(id = "2", name = "keep", ankiCropMode = "full")
        val back = AppSettings.withAnki(other, out)
        assertEquals(AppSettings.ankiOf(p), AppSettings.ankiOf(back))
        assertEquals("keep", back.name)
        assertEquals("2", back.id)
        assertEquals("full", back.ankiCropMode)
        assertEquals(false, back.ankiEnabled)
    }

    @Test
    fun `a field that did not arrive keeps the profile's value`() {
        val p = AnkiProfile(id = "1", name = "n", ankiDeck = "D", ankiTags = "t")
        val back = AppSettings.withAnki(p, mapOf("anki_tags" to "new", "anki_deck" to null))
        assertEquals("D", back.ankiDeck)
        assertEquals("new", back.ankiTags)
    }

    @Test
    fun `source ids come back as longs in the same order`() {
        assertEquals(listOf(30L, 10L, 20L), AppSettings.longs(listOf(30, 10L, 20)))
        assertEquals(emptyList<Long>(), AppSettings.longs(emptyList<Any>()))
        assertNull(AppSettings.longs(null))
    }

    private val noHidden = setOf("Character Dictionary")

    @Test
    fun `the tablet order leaves with index titles and without character dictionaries and comes back by folder`() {
        val disk = mapOf("JMdict [2026-10-30]" to "JMdict [2026-12-09]", "Shinmeikai" to "Shinmeikai", "JPDB" to "JPDB")
        val p = AnkiProfile(id = "1", name = "n", dictionaryOrder = listOf("JMdict [2026-10-30]", "Character Dictionary", "Gone", "Shinmeikai", "JPDB"), enabledDictionaries = setOf("JMdict [2026-10-30]", "Character Dictionary", "Gone", "Shinmeikai"))
        val out = AppSettings.dictOrderOf(p, disk, noHidden, null)
        assertEquals("""[{"t":"JMdict [2026-12-09]","l":"ja","on":true},{"t":"Shinmeikai","l":"ja","on":true},{"t":"JPDB","l":"ja","on":false}]""", out)
        val back = AppSettings.withDictOrder(p, disk, noHidden, """[{"t":"JPDB","l":"ja","on":true},{"t":"JMdict [2026-12-09]","l":"ja","on":false}]""")
        assertEquals(listOf("JPDB", "Character Dictionary", "Gone", "Shinmeikai", "JMdict [2026-10-30]"), back.dictionaryOrder)
        assertEquals(setOf("JPDB", "Character Dictionary", "Gone", "Shinmeikai"), back.enabledDictionaries)
    }

    @Test
    fun `all on is the empty set an all off list keeps one on and an unchanged list is not restamped`() {
        val disk = mapOf("A" to "A", "B" to "B")
        val p = AnkiProfile(id = "1", name = "n", dictionaryOrder = listOf("A", "B"), enabledDictionaries = setOf("A"))
        val on = AppSettings.withDictOrder(p, disk, noHidden, """[{"t":"B","l":"ja","on":true},{"t":"A","l":"ja","on":true}]""")
        assertEquals(emptySet<String>(), on.enabledDictionaries)
        assertEquals(listOf("B", "A"), on.dictionaryOrder)
        val off = AppSettings.withDictOrder(p, disk, noHidden, """[{"t":"B","l":"ja","on":false},{"t":"A","l":"ja","on":false}]""")
        assertEquals(setOf("B"), off.enabledDictionaries)
        assertEquals("[]", AppSettings.dictOrderOf(AnkiProfile(id = "2", name = "x"), emptyMap(), noHidden, null))
        val k = """[{"t":"A","l":"ja","on":true},{"t":"B","l":"ja","on":false},{"t":"Z","l":"ja","on":true}]"""
        assertEquals(k, AppSettings.dictOrderOf(p.copy(enabledDictionaries = setOf("A")), disk, noHidden, k))
    }

    @Test
    fun `the dictionary order is the main profile's whatever profile is active`() {
        val disk = mapOf("A" to "A", "B" to "B", "C" to "C")
        val main = AnkiProfile(id = "m", name = "main", dictionaryOrder = listOf("A", "B", "C"))
        val other = AnkiProfile(id = "o", name = "other", dictionaryOrder = listOf("C", "B", "A"), enabledDictionaries = setOf("C"))
        var raw = org.json.JSONArray(listOf(main, other).map { it.toJson() }).toString()
        var active = "m"
        val store = chimahon.anki.AnkiProfileStore({ raw }, { raw = it }, { active }, { active = it })
        val before = AppSettings.dictOrderOut(store, disk, noHidden, null)
        store.setActiveProfile("o")
        assertEquals(before, AppSettings.dictOrderOut(store, disk, noHidden, null))
        assertEquals("""[{"t":"A","l":"ja","on":true},{"t":"B","l":"ja","on":true},{"t":"C","l":"ja","on":true}]""", before)
        AppSettings.applyDictOrder(store, disk, noHidden, """[{"t":"C","l":"ja","on":true},{"t":"A","l":"ja","on":false},{"t":"B","l":"ja","on":true}]""")
        val profiles = store.getProfiles()
        assertEquals(listOf("C", "B", "A"), profiles.first { it.id == "o" }.dictionaryOrder)
        assertEquals(setOf("C"), profiles.first { it.id == "o" }.enabledDictionaries)
        assertEquals(listOf("C", "A", "B"), profiles.first { it.id == "m" }.dictionaryOrder)
        assertEquals(setOf("C", "B"), profiles.first { it.id == "m" }.enabledDictionaries)
        assertEquals("o", store.getActiveProfile().id)
    }

    private fun storeOf(vararg ps: AnkiProfile, active: String = ps.first().id): Pair<chimahon.anki.AnkiProfileStore, () -> String> {
        var raw = org.json.JSONArray(ps.map { it.toJson() }).toString()
        var act = active
        return chimahon.anki.AnkiProfileStore({ raw }, { raw = it }, { act }, { act = it }) to { act }
    }

    private val disk3 = mapOf("A" to "A", "B" to "B", "C" to "C")

    @Test
    fun `every tablet profile travels with a stable id and the active one does not`() {
        val (store, active) = storeOf(
            AnkiProfile(id = "m", name = "Default", dictionaryOrder = listOf("A", "B", "C")),
            AnkiProfile(id = "o", name = "Novels", dictionaryOrder = listOf("C", "B", "A"), enabledDictionaries = setOf("C")),
            active = "o",
        )
        val out = AppSettings.profilesOut(store, disk3, noHidden, null)
        val list = org.json.JSONArray(out)
        assertEquals(listOf("main", store.getProfiles()[1].syncId), (0 until list.length()).map { list.getJSONObject(it).getString("id") })
        assertEquals(12, store.getProfiles()[1].syncId.length)
        assertEquals("Novels", list.getJSONObject(1).getString("name"))
        assertEquals(out, AppSettings.profilesOut(store, disk3, noHidden, out))
        assertEquals("o", active())
        store.setActiveProfile("m")
        assertEquals(out, AppSettings.profilesOut(store, disk3, noHidden, out))
    }

    @Test
    fun `new renamed and deleted profiles arrive and the active one falls back to main`() {
        val (store, active) = storeOf(AnkiProfile(id = "m", name = "Default", dictionaryOrder = listOf("A", "B", "C"), ankiDeck = "Mine"), active = "m")
        val v1 = """[{"id":"main","name":"Main","order":[]},{"id":"aaaaaaaaaaaa","name":"Anime","order":[{"t":"C","l":"ja","on":true},{"t":"A","l":"ja","on":false},{"t":"B","l":"ja","on":true}]}]"""
        AppSettings.takeDicts(store, disk3, noHidden, mapOf(DictProfiles.KEY to v1))
        val made = store.getProfiles()[1]
        assertEquals("Anime", made.name)
        assertEquals("aaaaaaaaaaaa", made.syncId)
        assertEquals(listOf("C", "A", "B"), made.dictionaryOrder)
        assertEquals(setOf("C", "B"), made.enabledDictionaries)
        assertEquals("Mine", made.ankiDeck)
        assertEquals("Mine", store.getProfiles()[0].ankiDeck)
        store.setActiveProfile(made.id)
        AppSettings.takeDicts(store, disk3, noHidden, mapOf(DictProfiles.KEY to v1.replace("Anime", "Series")))
        assertEquals("Series", store.getProfiles()[1].name)
        assertEquals(made.id, active())
        AppSettings.takeDicts(store, disk3, noHidden, mapOf(DictProfiles.KEY to """[{"id":"main","name":"Main","order":[]},{"id":"aaaaaaaaaaaa","gone":true}]"""))
        assertEquals(listOf("m"), store.getProfiles().map { it.id })
        assertEquals("m", store.getActiveProfile().id)
    }

    @Test
    fun `an old client dict order changes main only and a local delete leaves a tombstone`() {
        val (store, active) = storeOf(
            AnkiProfile(id = "m", name = "Default", dictionaryOrder = listOf("A", "B", "C")),
            AnkiProfile(id = "o", name = "Novels", dictionaryOrder = listOf("A", "B", "C"), syncId = "aaaaaaaaaaaa"),
            active = "o",
        )
        AppSettings.takeDicts(store, disk3, noHidden, mapOf(DictOrder.KEY to """[{"t":"C","l":"ja","on":true},{"t":"B","l":"ja","on":false}]"""))
        assertEquals(listOf("A", "C", "B"), store.getProfiles()[0].dictionaryOrder)
        assertEquals(listOf("A", "B", "C"), store.getProfiles()[1].dictionaryOrder)
        assertEquals("o", active())
        val out = AppSettings.profilesOut(store, disk3, noHidden, null)
        store.deleteProfile("o")
        val after = AppSettings.profilesOut(store, disk3, noHidden, out)
        assertEquals(true, after.contains("\"gone\":true"))
        assertEquals(1, DictProfiles.live(after).size)
    }

    @Test
    fun `a profile that arrives by sync never becomes the active one and keeps the anki fields`() {
        val (store, active) = storeOf(AnkiProfile(id = "m", name = "Default", dictionaryOrder = listOf("A", "B", "C"), ankiDeck = "Mine", ankiTags = "t"), active = "m")
        val before = AppSettings.ankiOf(store.getActiveProfile())
        AppSettings.takeDicts(store, disk3, noHidden, mapOf(DictProfiles.KEY to """[{"id":"main","name":"Main","order":[]},{"id":"aaaaaaaaaaaa","name":"Anime","order":[]}]"""))
        assertEquals(2, store.getProfiles().size)
        assertEquals("m", active())
        assertEquals("m", store.getActiveProfile().id)
        assertEquals(before, AppSettings.ankiOf(store.getActiveProfile()))
        assertEquals(before, AppSettings.ankiOf(store.getProfiles()[1]))
    }

    @Test
    fun `a delete that arrives by sync goes through the given delete`() {
        val (store, _) = storeOf(AnkiProfile(id = "m", name = "Default"), AnkiProfile(id = "o", name = "Novels", syncId = "aaaaaaaaaaaa"))
        val deleted = mutableListOf<String>()
        AppSettings.takeDicts(store, disk3, noHidden, mapOf(DictProfiles.KEY to """[{"id":"main","name":"Main","order":[]},{"id":"aaaaaaaaaaaa","gone":true}]"""), { deleted += it; store.deleteProfile(it) })
        assertEquals(listOf("o"), deleted)
        assertEquals(listOf("m"), store.getProfiles().map { it.id })
    }

    @Test
    fun `a cloned profile has no sync id so it travels as its own profile`() {
        val orig = AnkiProfile(id = "o", name = "Novels", syncId = "aaaaaaaaaaaa")
        val clone = orig.copy(id = "c", name = "Copy", syncId = "")
        val (store, _) = storeOf(AnkiProfile(id = "m", name = "Default"), orig, clone)
        AppSettings.profilesOut(store, disk3, noHidden, null)
        val ids = store.getProfiles().map { it.syncId }
        assertEquals("aaaaaaaaaaaa", ids[1])
        assertEquals(12, ids[2].length)
        assertEquals(false, ids[1] == ids[2])
    }

    @Test
    fun `an unreadable profile list takes nothing and is not overwritten`() {
        var raw = "{broken"
        val store = chimahon.anki.AnkiProfileStore({ raw }, { raw = it }, { "m" }, { })
        val failed = runCatching { AppSettings.takeDicts(store, disk3, noHidden, mapOf(DictProfiles.KEY to """[{"id":"main","name":"Main","order":[]},{"id":"aaaaaaaaaaaa","name":"Anime","order":[]}]""")) }.isFailure
        assertEquals(true, failed)
        assertEquals("{broken", raw)
    }

    @Test
    fun `dict order still reaches main when the profiles list has no main entry`() {
        val (store, _) = storeOf(AnkiProfile(id = "m", name = "Default", dictionaryOrder = listOf("A", "B", "C")))
        AppSettings.takeDicts(store, disk3, noHidden, mapOf(
            DictProfiles.KEY to """[{"id":"aaaaaaaaaaaa","name":"Anime","order":[]}]""",
            DictOrder.KEY to """[{"t":"C","l":"ja","on":true},{"t":"B","l":"ja","on":false}]""",
        ))
        assertEquals(listOf("A", "C", "B"), store.getProfiles()[0].dictionaryOrder)
    }

    private fun corruptStore(): Triple<chimahon.anki.AnkiProfileStore, () -> String, () -> String> {
        var raw = "{broken"
        var act = "m"
        return Triple(chimahon.anki.AnkiProfileStore({ raw }, { raw = it }, { act }, { act = it }), { raw }, { act })
    }

    @Test
    fun `a corrupt list is told from an empty one and no write replaces it`() {
        val (store, raw, active) = corruptStore()
        assertEquals(true, store.isCorrupt())
        store.migrateIfEmpty("Default", chimahon.anki.AnkiProfileStore.LegacyAnkiValues(), emptyList())
        store.updateProfile(AnkiProfile(id = "x", name = "x"))
        store.addProfile(AnkiProfile(id = "y", name = "y"))
        store.edit { copy(name = "z") }
        store.deleteProfile("y")
        assertEquals("{broken", raw())
        assertEquals("m", active())
        var empty = ""
        val fresh = chimahon.anki.AnkiProfileStore({ empty }, { empty = it }, { "" }, { })
        assertEquals(false, fresh.isCorrupt())
        fresh.migrateIfEmpty("Default", chimahon.anki.AnkiProfileStore.LegacyAnkiValues(), emptyList())
        assertEquals(1, fresh.getProfiles().size)
    }

    @Test
    fun `while the list is unreadable the anki keys go out as recorded not as a blank default`() {
        val (store, _, _) = corruptStore()
        val out = AppSettings.ankiOut(store) { k -> if (k == "anki_deck") "Mine" else null }
        assertEquals(mapOf<String, Any?>("anki_deck" to "Mine"), out)
        val (ok, _) = storeOf(AnkiProfile(id = "m", name = "Default", ankiDeck = "D"))
        assertEquals("D", AppSettings.ankiOut(ok) { "x" }["anki_deck"])
    }

    @Test
    fun `edit reads and writes the named or active profile in one step`() {
        val (store, _) = storeOf(AnkiProfile(id = "m", name = "Default"), AnkiProfile(id = "o", name = "Novels"), active = "o")
        store.edit { copy(ankiDeck = "A") }
        store.edit("m") { copy(ankiDeck = "B") }
        store.edit("none") { copy(ankiDeck = "C") }
        assertEquals(listOf("B", "A"), store.getProfiles().map { it.ankiDeck })
    }

    @Test
    fun `after a reset the other devices profiles are adopted and no tombstone goes out`() {
        val (store, raw, _) = corruptStore()
        assertEquals("{broken", store.resetCorrupt())
        assertEquals("[]", raw())
        store.migrateIfEmpty("Default", chimahon.anki.AnkiProfileStore.LegacyAnkiValues(), listOf("A", "B", "C"))
        val file = java.io.File.createTempFile("sync", ".json").also { it.deleteOnExit() }
        val settings = chimahon.settings.KumahonSettings.sync(chimahon.settings.KumahonSettings.ANDROID, file, { "tab" })
        settings.reset(mapOf(DictProfiles.KEY to AppSettings.profilesOut(store, disk3, noHidden, null)), DictOrder.KEY, DictProfiles.KEY)
        val theirs = """[{"id":"main","name":"Main","order":[]},{"id":"aaaaaaaaaaaa","name":"Anime","order":[]},{"id":"bbbbbbbbbbbb","name":"Novels","order":[]}]"""
        val answer = org.json.JSONObject().put("shared.dict_profiles", org.json.JSONObject().put("v", theirs).put("t", 5L).put("by", "pc"))
        val values = mapOf<String, Any?>(DictProfiles.KEY to AppSettings.profilesOut(store, disk3, noHidden, settings.recorded(DictProfiles.KEY) as? String))
        settings.incoming(answer, values) { AppSettings.takeDicts(store, disk3, noHidden, it); emptySet() }
        assertEquals(listOf("Default", "Anime", "Novels"), store.getProfiles().map { it.name })
        val out = AppSettings.profilesOut(store, disk3, noHidden, settings.recorded(DictProfiles.KEY) as? String)
        assertEquals(false, out.contains("gone"))
        assertEquals(3, DictProfiles.live(out).size)
    }
}
