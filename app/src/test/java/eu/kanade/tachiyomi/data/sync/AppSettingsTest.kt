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
}
