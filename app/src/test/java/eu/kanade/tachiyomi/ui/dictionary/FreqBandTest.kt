package eu.kanade.tachiyomi.ui.dictionary

import chimahon.Frequency
import chimahon.FrequencyEntry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class FreqBandTest {
    private fun e(vararg v: Int) = FrequencyEntry("d", v.map { Frequency(it, it.toString()) }.toTypedArray())

    @Test
    fun `best rank of all lists picks the band`() {
        assertEquals("Very common", FreqBand.of(listOf(e(12_000), e(2_841)))!!.label)
        assertEquals("Common", FreqBand.of(listOf(e(9_999)))!!.label)
        assertEquals("Uncommon", FreqBand.of(listOf(e(25_000)))!!.label)
        assertEquals("rank 45 000", FreqBand.of(listOf(e(45_000)))!!.detail)
        assertNull(FreqBand.of(listOf(e(0))))
        assertNull(FreqBand.of(emptyList()))
    }

    @Test
    fun `tag colours by kind`() {
        val green = FreqBand.tagColour("common", null)
        val blue = FreqBand.tagColour("n", "n")
        val grey = FreqBand.tagColour("uk", "uk")
        assertEquals(blue, FreqBand.tagColour("adj-na", null))
        assertEquals(blue, FreqBand.tagColour("vs", null))
        assertEquals(green, FreqBand.tagColour("★", null))
        assertEquals(grey, FreqBand.tagColour("abbr", null))
        assert(green != blue && blue != grey)
    }
}
