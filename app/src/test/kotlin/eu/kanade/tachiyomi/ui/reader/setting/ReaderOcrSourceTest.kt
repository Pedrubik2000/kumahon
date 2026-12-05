package eu.kanade.tachiyomi.ui.reader.setting

import eu.kanade.tachiyomi.data.ocr.OcrEngineType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference

class ReaderOcrSourceTest {

    @Test
    fun `automatic preserves the existing OCR pipeline`() {
        val source = ReaderOcrSource.AUTOMATIC

        assertTrue(source.usesPersistentCache)
        assertNull(source.recognitionEngine)
    }

    @Test
    fun `explicit sources have strict policies`() {
        assertFalse(ReaderOcrSource.GOOGLE_LENS.usesPersistentCache)
        assertEquals(OcrEngineType.CLOUD, ReaderOcrSource.GOOGLE_LENS.recognitionEngine)

        assertFalse(ReaderOcrSource.LOCAL.usesPersistentCache)
        assertEquals(OcrEngineType.LOCAL, ReaderOcrSource.LOCAL.recognitionEngine)
    }

    @Test
    fun `local source is only offered when available`() {
        assertEquals(ReaderOcrSource.entries, ReaderOcrSource.availableSources(localOcrAvailable = true))
        assertFalse(ReaderOcrSource.LOCAL in ReaderOcrSource.availableSources(localOcrAvailable = false))
    }

    @Test
    fun `a stored mokuro setting is no longer a source`() {
        assertTrue(ReaderOcrSource.entries.none { it.name == "MOKURO" })
    }

    @Test
    fun `preference key is app state scoped per manga`() {
        val firstMangaKey = readerOcrSourcePreferenceKey(1)
        val secondMangaKey = readerOcrSourcePreferenceKey(2)

        assertNotEquals(firstMangaKey, secondMangaKey)
        assertTrue(Preference.isAppState(firstMangaKey))
        assertTrue(Preference.isAppState(secondMangaKey))
    }
}
