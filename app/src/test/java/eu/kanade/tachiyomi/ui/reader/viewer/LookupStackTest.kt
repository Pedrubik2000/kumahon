package eu.kanade.tachiyomi.ui.reader.viewer

import eu.kanade.tachiyomi.ui.dictionary.TabInfo
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.junit.jupiter.api.Test

class LookupStackTest {

    private fun lookup(query: String, sentence: String = "", offset: Int = 0) = LookupFrame(
        id = query,
        query = query,
        sentence = sentence,
        sentenceOffset = offset,
        results = emptyList(),
        styles = emptyList(),
        mediaDataUris = emptyMap(),
        existingExpressions = emptySet(),
    )

    @Test
    fun `a lookup from an earlier tab drops the tabs after it`() {
        val stack = LookupStack().push(lookup("給食")).push(lookup("給")).push(lookup("食"))
        stack.currentFrame?.query shouldBe "食"
        val again = stack.select(0).push(lookup("センター"))
        again.stack.map { it.query } shouldBe listOf("給食", "センター")
        again.activeIndex shouldBe 1
        again.buildTabs() shouldBe listOf(TabInfo("給食", false), TabInfo("センター", true))
    }

    @Test
    fun `back and tab picks stay inside the stack`() {
        val stack = LookupStack().push(lookup("a")).push(lookup("b"))
        stack.back().activeIndex shouldBe 0
        stack.back().back().activeIndex shouldBe 0
        stack.select(5) shouldBeSameInstanceAs stack
        stack.select(-1) shouldBeSameInstanceAs stack
        LookupStack().back().currentFrame shouldBe null
    }

    @Test
    fun `a late result patches its own lookup wherever it is, or nothing once it is gone`() {
        val stack = LookupStack().push(lookup("a")).push(lookup("b"))
        val patched = stack.select(1).patch("a") { it.copy(existingExpressions = setOf("a")) }
        patched.stack[0].existingExpressions shouldBe setOf("a")
        patched.activeIndex shouldBe 1
        val gone = stack.select(0).push(lookup("c"))
        gone.patch("b") { error("not called") } shouldBeSameInstanceAs gone
    }

    @Test
    fun `a word looked up inside the popup loses spaces and punctuation`() {
        LookupStack.cleanQuery(" 「給食」、 ") shouldBe "給食"
        LookupStack.cleanQuery("食べた！？") shouldBe "食べた"
        LookupStack.cleanQuery("…。") shouldBe ""
        tabLabel("一二三四五六七八九十一二三四五六七八") shouldBe "一二三四五六七八九十一二三四五六"
    }

    @Test
    fun `a lookup inside the popup keeps the sentence and place it came from`() {
        val frame = lookup("給食", sentence = "給食センターへ", offset = 3)
        LookupStack.sentence(null, frame, "page text") shouldBe "給食センターへ"
        LookupStack.sentence(" ", null, "page text") shouldBe "page text"
        LookupStack.sentence("own", frame, "page text") shouldBe "own"
        LookupStack.offset(null, null, frame, "page text", 0) shouldBe 3
        LookupStack.offset("ab", 9, frame, "page text", 0) shouldBe 2
        LookupStack.offset(null, null, null, "page", 7) shouldBe 4
    }

    private fun tabLabel(query: String) = LookupStack().push(lookup(query)).buildTabs().single().label
}
