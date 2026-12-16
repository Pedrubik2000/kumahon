package eu.kanade.tachiyomi.ui.reader

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class DoublePageShiftTest {

    private val pages = listOf(false, true, false, false)

    @Test
    fun `no page selected yet does not crash and does not shift`() {
        shiftsDoublePage(-1, pages) { it } shouldBe false
        shiftsDoublePage(-1, null) { it: Boolean -> it } shouldBe false
    }

    @Test
    fun `wide pages before the current one count`() {
        shiftsDoublePage(0, pages) { it } shouldBe false
        shiftsDoublePage(1, pages) { it } shouldBe true
        shiftsDoublePage(2, pages) { it } shouldBe true
        shiftsDoublePage(3, pages) { it } shouldBe false
    }

    @Test
    fun `a page past the end counts every page`() {
        shiftsDoublePage(9, pages) { it } shouldBe false
    }
}
