package eu.kanade.tachiyomi.data.sync

import chimahon.anki.AnkiProfile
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

    private fun storeOf(vararg ps: AnkiProfile, active: String = ps.first().id): Pair<chimahon.anki.AnkiProfileStore, () -> String> {
        var raw = org.json.JSONArray(ps.map { it.toJson() }).toString()
        var act = active
        return chimahon.anki.AnkiProfileStore({ raw }, { raw = it }, { act }, { act = it }) to { act }
    }

    @Test
    fun `every profile but main gets a stable sync id and a clone gets its own`() {
        val orig = AnkiProfile(id = "o", name = "Novels", syncId = "aaaaaaaaaaaa")
        val (store, _) = storeOf(AnkiProfile(id = "m", name = "Default"), orig, orig.copy(id = "c", name = "Copy", syncId = ""))
        AppSettings.ensureSyncIds(store)
        val ids = store.getProfiles().map { AppSettings.syncIdOf(store, it) }
        assertEquals(DictProfiles.MAIN, ids[0])
        assertEquals("aaaaaaaaaaaa", ids[1])
        assertEquals(12, ids[2].length)
        AppSettings.ensureSyncIds(store)
        assertEquals(ids, store.getProfiles().map { AppSettings.syncIdOf(store, it) })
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
}
