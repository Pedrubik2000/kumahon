package eu.kanade.presentation.reader.glass

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class GlassCompareTest {

    @Test
    fun `choices and the order they are made in`() {
        assertEquals(listOf("original", "cugan-clean", "waifu2x"), compareChoices(pc = false))
        assertEquals(listOf("original", "cugan-clean", "mangajanai48", "illustrationjanai", "waifu2x"), compareChoices(pc = true))
        assertEquals(listOf("waifu2x", "cugan-clean"), compareMakeOrder(pc = false))
        assertEquals(listOf("waifu2x", "cugan-clean", "mangajanai48", "illustrationjanai"), compareMakeOrder(pc = true))
        assertEquals(listOf("Real-CUGAN clean", "MangaJaNai", "IllustrationJaNai", "waifu2x"), eu.kanade.tachiyomi.ui.reader.viewer.PageUpscaler.MODELS.map(::modelLabel))
    }

    @Test
    fun `old saved choices map to the four models`() {
        val m = eu.kanade.tachiyomi.ui.reader.viewer.PageUpscaler
        assertEquals("cugan-clean", m.modelName("best"))
        assertEquals("cugan-clean", m.modelName("nomos"))
        assertEquals("cugan-clean", m.modelName("mangajanai"))
        assertEquals("waifu2x", m.modelName("fast"))
        assertEquals("mangajanai48", m.modelName("mangajanai48"))
        assertEquals("illustrationjanai", m.modelName("illustrationjanai"))
        assertEquals(listOf("mangajanai48", "illustrationjanai"), m.MODELS.filter(m::pcOnly))
    }

    @Test
    fun `seconds and the model the button sets`() {
        assertEquals("4.1", compareSeconds(4123))
        assertEquals("15.0", compareSeconds(15000))
        assertNull(compareUse("original"))
        assertEquals("mangajanai48", compareUse("mangajanai48"))
    }
}
