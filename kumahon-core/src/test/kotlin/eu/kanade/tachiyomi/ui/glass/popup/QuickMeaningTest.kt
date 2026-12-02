package eu.kanade.tachiyomi.ui.glass.popup

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class QuickMeaningTest {
    private val ol = """[{"type":"structured-content","content":[
        {"tag":"span","data":{"content":"part-of-speech"},"content":"expression"},
        {"tag":"ol","content":[
          {"tag":"li","content":"excuse me; pardon me"},{"tag":"li","content":"I'm sorry"},
          {"tag":"li","content":"thank you"},{"tag":"li","content":"fourth sense"}]}]}]"""

    @Test
    fun `three numbered lines, the part of speech as a tag, the rest counted`() {
        val c = QuickMeaning.of(listOf(Triple("Jitendex", ol, ""), Triple("JMdict", "[\"hello\"]", ""), Triple("JMdict", "[\"again\"]", "")))!!
        c.dictionary shouldBe "Jitendex"
        c.tags shouldBe listOf("expression")
        c.lines shouldBe listOf("excuse me; pardon me", "I'm sorry", "thank you")
        c.others shouldBe listOf("JMdict")
        c.hidden shouldBe 2 // the 4th sense + one other dictionary
    }

    @Test
    fun `an entry without meaning text is skipped, none at all is null`() {
        QuickMeaning.of(listOf(Triple("A", "[]", ""), Triple("B", "plain meaning", "n")))!!.dictionary shouldBe "B"
        QuickMeaning.of(listOf(Triple("A", "[]", ""))) shouldBe null
    }

    @Test
    fun `a line naming only the word type is not a meaning`() {
        QuickMeaning.labelOnly("（名 sust.）スル") shouldBe true
        QuickMeaning.labelOnly("①En una sociedad de clases, apropiación") shouldBe false
        QuickMeaning.labelOnly("excuse me; pardon me") shouldBe false
    }
}
