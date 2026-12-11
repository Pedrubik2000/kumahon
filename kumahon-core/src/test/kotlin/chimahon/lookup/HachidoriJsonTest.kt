package chimahon.lookup

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class HachidoriJsonTest {
    private val sample = HachidoriJsonTest::class.java.getResourceAsStream("/hachidori/lookup-tabesaserarenakatta.json")!!.use { it.readBytes().toString(Charsets.UTF_8) }

    @Test fun theEngineReplyBecomesTheLookupResultsTheLookupPopupDraws() {
        val r = HachidoriJson.results(sample).single()
        r.matched shouldBe "食べさせられなかった"
        r.deinflected shouldBe "食べる"
        r.process.map { it.name } shouldBe listOf("-た", "negative", "potential or passive", "causative")
        r.term.expression shouldBe "食べる"
        r.term.reading shouldBe "たべる"
        r.term.rules shouldBe "v1"
        r.term.glossaries.single().dictName shouldBe "Rich"
        r.term.glossaries.single().glossary shouldBe "[\"to eat\",\"to live on\"]"
        r.term.glossaries.single().definitionTags shouldBe "v1"
        r.term.frequencies.single().frequencies.single().value shouldBe 321
        r.term.frequencies.single().frequencies.single().displayValue shouldBe "321"
        r.term.pitches.single().pitchPositions.toList() shouldBe listOf(2)
        r.preprocessorSteps shouldBe 0
    }

    @Test fun anEmptyReplyAndTheStylesListParse() {
        HachidoriJson.lookup("""{"results":[],"dictionaryCount":0}""").results shouldBe emptyList()
        HachidoriJson.lookup(sample, """[{"dictionary":"Rich","styles":".a{color:red}"}]""").styles.single().styles shouldBe ".a{color:red}"
        HachidoriJson.lookup(sample).error shouldBe null
    }

    @Test fun aKanjiReplyParsesAndAnEmptyOneIsNull() {
        val k = HachidoriJson.kanji("""{"character":"食","entries":[{"dictionary":"K","onyomi":"ショク","kunyomi":"た.べる","tags":"t","definitions":["eat"],"stats":[{"name":"strokes","value":"9"}]}],"frequencies":[]}""")!!
        k.character shouldBe "食"
        k.entries.single().kunyomi shouldBe "た.べる"
        k.entries.single().stats shouldBe mapOf("strokes" to "9")
        HachidoriJson.kanji("""{"character":"","entries":[],"frequencies":[]}""") shouldBe null
    }
}
