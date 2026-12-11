package eu.kanade.tachiyomi.data.sync

import chimahon.anki.AnkiProfile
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
}
