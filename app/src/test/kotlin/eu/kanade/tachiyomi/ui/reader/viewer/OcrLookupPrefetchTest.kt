package eu.kanade.tachiyomi.ui.reader.viewer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OcrLookupPrefetchTest {

    private fun block(vararg lines: String) = OcrTextBlock(0f, 0f, 1f, 1f, lines.toList())

    @Test
    fun `queries are what a tap on every word character sends, once each`() {
        // "。" is no start char; the run stops at it; the same text in two blocks is one query
        val q = OcrLookupPrefetch.queries(listOf(block("ABC。DE"), block("DE")))
        assertEquals(listOf("ABC", "BC", "C", "DE", "E"), q)
    }

    @Test
    fun `a page is capped`() {
        val q = OcrLookupPrefetch.queries(listOf(block("あ".repeat(400))))
        assertEquals(250, q.size)
    }

    @Test
    fun `nothing is warmed twice`() {
        OcrLookupPrefetch.markWarmed(listOf("ZZ1", "ZZ2"))
        assertEquals(listOf("ZZ3"), OcrLookupPrefetch.notWarmed(listOf("ZZ1", "ZZ3", "ZZ2")))
    }
}
