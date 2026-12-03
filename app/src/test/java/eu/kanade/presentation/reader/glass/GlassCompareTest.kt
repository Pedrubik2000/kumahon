package eu.kanade.presentation.reader.glass

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class GlassCompareTest {

    @Test
    fun `choices and the order they are made in`() {
        assertEquals(listOf("original", "best", "fast"), compareChoices(pc = false))
        assertEquals(listOf("original", "best", "fast", "mangajanai"), compareChoices(pc = true))
        assertEquals(listOf("fast", "best"), compareMakeOrder(pc = false))
        assertEquals(listOf("fast", "best", "mangajanai"), compareMakeOrder(pc = true))
    }

    @Test
    fun `seconds and the model the button sets`() {
        assertEquals("4.1", compareSeconds(4123))
        assertEquals("15.0", compareSeconds(15000))
        assertNull(compareUse("original"))
        assertEquals("best", compareUse("best"))
    }
}
