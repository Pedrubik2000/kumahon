package eu.kanade.tachiyomi.ui.dictionary

import chimahon.Frequency
import chimahon.FrequencyEntry
import chimahon.LookupResult
import chimahon.TermResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SortLookupResultsTest {
    private fun r(word: String, matched: String, vararg ranks: Int) = LookupResult(
        matched, word, emptyArray(),
        TermResult(word, "", "", emptyArray(), ranks.map { FrequencyEntry("d", arrayOf(Frequency(it, "$it"))) }.toTypedArray(), emptyArray()),
        0,
    )

    @Test
    fun `longest match first, then best rank, words without a rank last`() {
        val rare = r("A", "生", 40_000)
        val none = r("B", "生")
        val common = r("C", "生", 90_000, 1_200)
        val longer = r("D", "生き", 99_000)
        val sorted = sortLookupResults(listOf(rare, none, common, longer), byFrequency = true) { 0 }
        assertEquals(listOf("D", "C", "A", "B"), sorted.map { it.term.expression })
    }

    @Test
    fun `switch off keeps dictionary then engine order`() {
        val a = r("A", "生", 40_000)
        val b = r("B", "生", 10)
        assertEquals(listOf("A", "B"), sortLookupResults(listOf(a, b), byFrequency = false) { 0 }.map { it.term.expression })
    }
}
