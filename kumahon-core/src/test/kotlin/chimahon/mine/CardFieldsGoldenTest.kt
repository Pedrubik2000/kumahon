package chimahon.mine

import chimahon.Cloze
import chimahon.DictionaryStyle
import chimahon.Frequency
import chimahon.FrequencyEntry
import chimahon.GlossaryEntry
import chimahon.LookupResult
import chimahon.MediaInfo
import chimahon.PitchEntry
import chimahon.TermResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

class CardFieldsGoldenTest {

    private fun fill(
        template: String,
        result: LookupResult,
        cloze: Cloze? = null,
        media: MediaInfo? = null,
        shot: String? = "shot.webp",
        word: String? = "word.mp3",
        sentenceAudio: String? = "sent.m4a",
        selectedDict: String? = null,
        popup: String? = null,
        index: Int? = null,
        styles: List<DictionaryStyle> = emptyList(),
        export: ExportMediaContext? = null,
        withSession: WithLookupSession = { null },
    ): String = CardFields.formatField(template, result, cloze, media, shot, word, sentenceAudio, selectedDict, popup, index, styles, export, withSession)

    private fun parse(json: String) = CardFields.parseFieldMap(json)
    private fun cloze(sentence: String, offset: Int, expression: String, reading: String, matched: String?) =
        CardFields.buildCloze(sentence, offset, expression, reading, matched)
    private fun furiHtml(e: String, r: String) = CardFields.buildFuriganaHtml(e, r)
    private fun furiPlain(e: String, r: String) = CardFields.buildFuriganaPlain(e, r)
    private fun refs(e: ExportMediaContext) = e.references.joinToString("|") { "${it.dictionary}:${it.path}:${it.placeholder}" }

    private fun gloss(dict: String, body: String, defTags: String = "", termTags: String = "") = GlossaryEntry(dict, body, defTags, termTags)

    private fun result(
        expression: String = "食べる",
        reading: String = "たべる",
        rules: String = "v1",
        matched: String = "食べた",
        glossaries: List<GlossaryEntry> = listOf(
            gloss("JMdict", "to eat", "v1 vt", "common"),
            gloss("大辞林", """["to consume","to live on"]""", "", "P1 common"),
            gloss("Daijirin <2>", "line1\nline2 & <b>", "n"),
        ),
        frequencies: List<FrequencyEntry> = listOf(
            FrequencyEntry("JPDB", arrayOf(Frequency(1200, "1200"), Frequency(3000, "3000㋕"))),
            FrequencyEntry("Innocent Ranked", arrayOf(Frequency(0, "0"), Frequency(800, ""))),
            FrequencyEntry("BCCWJ_Freq", arrayOf(Frequency(15000, "15000"))),
            FrequencyEntry("JPDB", arrayOf(Frequency(77, "77"))),
        ),
        pitches: List<PitchEntry> = listOf(PitchEntry("NHK", intArrayOf(2)), PitchEntry("Suzuki", intArrayOf(0, 2))),
    ) = LookupResult(
        matched = matched,
        deinflected = expression,
        process = emptyArray(),
        term = TermResult(expression, reading, rules, glossaries.toTypedArray(), frequencies.toTypedArray(), pitches.toTypedArray()),
        preprocessorSteps = 0,
    )

    private val sentence = "昨日は寿司を食べた<んです>&そう。"
    private val cl = cloze(sentence, sentence.indexOf("食べた"), "食べる", "たべる", "食べた")
    private val media = MediaInfo("鬼滅の刃 <1>", "第3巻 & 4")

    private val css = """
        :root { color: red; }
        body { margin: 0 }
        .gloss-sc-ul { padding: 1px; & li { color: blue } &:hover { color: green } }
        @media (max-width: 600px) { .a, .b > .c { font-size: 10px } }
        @import url("x.css");
        @font-face { font-family: X; src: url(a.ttf) }
        @keyframes k { from { top: 0 } to { top: 1px } }
        /* comment */
        html[lang="ja"] .x { color: red }
        div[data-a="1,2"], span:is(.a, .b) { display: none }
        a { background: url(javascript:alert(1)); }
        <style>p { margin: 0 }</style>
        @supports (display: grid) { .g { display: grid } }
    """.trimIndent()

    private val styles = listOf(
        DictionaryStyle("JMdict", css),
        DictionaryStyle("Daijirin <2>", "plain: declaration;"),
        DictionaryStyle("大辞林", "   "),
        DictionaryStyle("Unused", ".u { x: y }"),
    )

    private val structured = listOf(
        """{"type":"structured-content","content":[{"tag":"ul","content":[{"tag":"li","content":"one"},{"tag":"li","content":[{"tag":"ul","content":[{"tag":"li","content":"nested a"},{"tag":"li","content":"nested b"}]}]}]}]}""",
        """{"type":"structured-content","content":{"tag":"table","content":[{"tag":"tr","content":[{"tag":"th","content":"h","colSpan":2},{"tag":"td","content":"c","rowSpan":3}]},{"tag":"tr","content":[{"tag":"td","content":"x"}]}]}}""",
        """{"tag":"table","content":[{"tag":"thead","content":[{"tag":"tr","content":[{"tag":"th","content":"H"}]}]},{"tag":"tbody","content":[{"tag":"tr","content":[{"tag":"td","content":"B"}]}]}]}""",
        """{"tag":"img","path":"img/a b.png","width":30,"height":20,"sizeUnits":"em","alt":"A \"x\"","title":"t"}""",
        """{"type":"image","path":"m/mono.svg?v=2","appearance":"monochrome","width":10}""",
        """{"tag":"img","src":"https://example.com/x.png"}""",
        """{"tag":"img","path":"data:image/png;base64,AAAA"}""",
        """{"tag":"img"}""",
        """{"tag":"span","data":{"content":"glossary","class":"a b","someKey":"v<","日本":1,"n":null},"content":"data"}""",
        """{"tag":"div","data":{"content":"attribution"},"content":"hidden"}""",
        """{"tag":"div","style":{"fontSize":"80%","marginTop":1,"marginLeft":0.5,"padding":[1,"2px"],"color":null,"textAlign":"center"},"content":"styled"}""",
        """{"tag":"p","content":"para"}""",
        """{"tag":"ol","content":[{"tag":"li","content":"x"}]}""",
        """{"tag":"a","href":"https://e.com/?a=1&b=\"2\"","title":"T","lang":"ja","id":"i1","content":"link"}""",
        """{"tag":"details","open":true,"content":[{"tag":"summary","content":"s"},"body"]}""",
        """{"tag":"div","content":[{"tag":"br"},{"tag":"hr"},"a\nb",5,true]}""",
        """{"type":"ruby","headword":"漢字","reading":"かんじ"}""",
        """{"type":"ruby","headword":"かな","reading":"かな"}""",
        """{"content":["bare","list"]}""",
        """[{"tag":"span","content":"in array"},"tail"]""",
        """["only one"]""",
        """["a","b","c"]""",
        """["<x>","&"]""",
        """{"tag":"span","content":["a","b"]}""",
        """{"tag":"ruby","content":["自",{"tag":"rt","content":"じ"}]}""",
        """{ broken json""",
        """[broken""",
        "plain & <text>\\nsecond\r\nthird",
        "   ",
    )

    private fun snapshot(): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        val r = result()

        for (m in Marker.ALL + listOf("search-query", "url", "unknown-marker", "", "single-glossary-", "single-glossary-all")) {
            out["marker/$m"] = fill("{$m}", r, cl, media, popup = "pop & <up>\\nline2", selectedDict = null)
        }
        for (m in Marker.ALL) {
            out["marker-bare/$m"] = fill("{$m}", result(glossaries = emptyList(), frequencies = emptyList(), pitches = emptyList(), rules = ""), null, null, null, null, null)
        }
        out["marker/selected-glossary+dict"] = fill("{selected-glossary}", r, cl, selectedDict = "Daijirin", styles = styles)
        out["marker/selected-glossary+blank"] = fill("{selected-glossary}", r, cl, selectedDict = " ", index = 1)
        out["marker/selected-glossary+none"] = fill("{selected-glossary}", r, cl, selectedDict = null)
        for (i in listOf(-1, 0, 1, 2, 9)) {
            for (m in listOf(Marker.GLOSSARY, Marker.GLOSSARY_FIRST, Marker.GLOSSARY_PLAIN, Marker.GLOSSARY_BRIEF, Marker.GLOSSARY_PLAIN_NO_DICT)) {
                out["glossary-index/$i/$m"] = fill("{$m}", r, index = i)
            }
        }
        out["marker/glossary-with-styles"] = fill("{glossary}", r, styles = styles)
        out["marker/glossary-first-with-styles"] = fill("{glossary-first}", r, styles = styles)
        out["marker/glossary-brief-with-styles"] = fill("{glossary-brief}", r, styles = styles)

        for (m in listOf(
            "single-glossary-JMdict", "single-glossary-jmdict-brief", "single-glossary-JMdict-first", "single-glossary-JMdict-plain",
            "single-glossary-Daijirin-no-dictionary", "single-glossary-Daijirin-first-brief", "single-glossary-all-plain-first",
            "single-glossary-all-no-dictionary-plain", "single-glossary-all-brief", "single-glossary-nomatch", "single-glossary-brief",
            "single-glossary-no-dictionary", "single-glossary-大辞林", "single-glossary-JMdict-PLAIN-FIRST",
        )) {
            out["dyn-glossary/$m"] = fill("{$m}", r, styles = styles)
        }
        for (m in listOf(
            "single-frequency-JPDB", "single-frequency-jpdb", "single-frequency-Innocent-Ranked", "single-frequency-innocent_ranked",
            "single-frequency-BCCWJ-Freq", "single-frequency-number-JPDB", "single-frequency-number-Innocent Ranked",
            "single-frequency-number-", "single-frequency-", "single-frequency-none", "single-frequency-number-none",
        )) {
            out["dyn-frequency/$m"] = fill("{$m}", r)
        }
        out["frequencies/empty"] = fill("{frequencies}{frequency-lowest}{frequency-harmonic-rank}{frequency-average-rank}", result(frequencies = emptyList()))
        out["frequencies/allzero"] = fill("{frequencies}|{frequency-lowest}|{single-frequency-X}", result(frequencies = listOf(FrequencyEntry("X", arrayOf(Frequency(0, "0"))))))
        out["frequencies/display-lowest"] = fill("{frequency-lowest}", result(frequencies = listOf(FrequencyEntry("A", arrayOf(Frequency(5, "5k"))), FrequencyEntry("B", arrayOf(Frequency(9, "9"))))))
        out["frequencies/nodisplay-lowest"] = fill("{frequency-lowest}", result(frequencies = listOf(FrequencyEntry("A", arrayOf(Frequency(5, ""))))))

        out["template/mixed"] = fill("<b>{expression}</b> ({reading})<br>{glossary-first-no-dictionary}{unknown}{screenshot}{word-audio}", r, cl, media, styles = styles)
        out["template/no-markers"] = fill("just text <i>html</i>", r)
        out["template/blank"] = fill("   ", r)
        out["template/multiline-marker"] = fill("{a\nb}", r)
        out["template/none-filenames"] = fill("{screenshot}|{word-audio}|{audio}|{sentence-audio}", r, shot = null, word = null, sentenceAudio = null)

        val fieldMaps = listOf(
            "", "{}", "  ", "not json",
            """{"Word":"{expression}","Reading":"{reading}","Sentence":"{sentence}"}""",
            """{"A":"TARGET_WORD","B":"READING","C":"FURIGANA","D":"DEFINITION","E":"SENTENCE","F":"FREQUENCY","G":"PITCH_ACCENT","H":"NONE"}""",
            """{"A":"TARGET_WORD, READING , NONE, DEFINITION","B":"TARGET_WORD,UNKNOWN","C":"  ","D":"plain text","E":"<b>x</b>","F":"NONE"}""",
            """{"A":"{glossary}","B":"{a}{b"}""",
        )
        for ((i, j) in fieldMaps.withIndex()) {
            out["fieldmap/$i"] = parse(j).entries.joinToString("\n") { "${it.key}=${it.value}" }
        }
        val fm = parse(fieldMaps[4])
        out["buildFields"] = CardFields.buildFields(r, fm, cl, media, "s.webp", "w.mp3", "sa.m4a", null, null, null, emptyList(), null, { null })
            .entries.joinToString("\n") { "${it.key}=${it.value}" }

        for ((i, g) in structured.withIndex()) {
            val entry = result(glossaries = listOf(gloss("Dict", g, "tag1 tag2", "")))
            out["structured/$i/html"] = fill("{glossary}", entry, styles = listOf(DictionaryStyle("Dict", ".gloss-sc-span { color: red }")))
            out["structured/$i/plain"] = fill("{glossary-plain}", entry)
            val export = ExportMediaContext()
            out["structured/$i/export"] = fill("{glossary-brief}", entry, export = export) + "#" + refs(export)
        }
        run {
            val export = ExportMediaContext()
            val entry = result(
                glossaries = listOf(
                    gloss("D1", """{"tag":"img","path":"a/b.PNG?x=1"}"""),
                    gloss("D1", """{"tag":"img","path":"a/b.PNG?x=1"}"""),
                    gloss("D2", """{"tag":"img","path":"a/b.PNG?x=1"}"""),
                    gloss("D2", """{"tag":"img","path":"noext"}"""),
                    gloss("D2", """{"tag":"img","path":"c/d.we!rd"}"""),
                ),
            )
            out["export/many"] = fill("{glossary}", entry, export = export) + "#" + refs(export)
        }

        out["glossary/definition-tags-and-dict-repeat"] = fill(
            "{glossary}",
            result(glossaries = listOf(gloss("A", "x", "t1  t2"), gloss("A", "y", ""), gloss("B", "z", "t3"), gloss("", "w", ""))),
        )
        out["glossary/empty-content"] = fill("{glossary}|{glossary-plain}", result(glossaries = listOf(gloss("A", "", ""))))
        out["glossary/filter-excludes-all"] = fill("{selected-glossary}", r, selectedDict = "zzz")
        out["glossary/dict-attr-escape"] = fill("{glossary}", result(glossaries = listOf(gloss("A\"B&C\u001F\u0000", "x"))), styles = listOf(DictionaryStyle("A\"B&C\u001F\u0000", ".x{y:z}")))
        out["glossary/css-quote-escape"] = fill("{glossary}", result(glossaries = listOf(gloss("a\\b\"c\nd", "x"))), styles = listOf(DictionaryStyle("a\\b\"c\nd", ".x{y:z}")))

        val furi = listOf(
            "食べる" to "たべる", "食べ物" to "たべもの", "振り返る" to "ふりかえる", "お願い" to "おねがい", "日本語" to "にほんご",
            "大人" to "おとな", "明日" to "あした", "人々" to "ひとびと", "ひらがな" to "ひらがな", "カタカナ" to "かたかな",
            "ガラス" to "がらす", "ガラス" to "ガラス", "見る" to "みる", "美しい" to "うつくしい", "走った" to "はしった",
            "漢字" to "", "漢字" to "漢字", "" to "かな", "  " to "かな", "書き込む" to "かきこむ", "取り扱い" to "とりあつかい",
            "<漢&字>" to "<か&ん>", "勉強する" to "べんきょうする", "お母さん" to "おかあさん", "ゲームする" to "げーむする",
            "歩く" to "あるく", "一人" to "ひとり", "引っ越し" to "ひっこし", "行く" to "ゆく", "凄い" to "すごい",
            "食べる" to "のむ", "入れ替わる" to "いれかわる", "ＡＢＣ" to "えーびーしー", "123" to "いちにさん",
        )
        for ((i, p) in furi.withIndex()) {
            out["furigana/$i/${p.first}/${p.second}/html"] = furiHtml(p.first, p.second)
            out["furigana/$i/${p.first}/${p.second}/plain"] = furiPlain(p.first, p.second)
            out["furigana/$i/${p.first}/${p.second}/cloze-kana"] = cloze("文", 0, p.first, p.second, null).bodyKana
        }
        out["furigana/marker"] = fill("{furigana}|{furigana-plain}", result(expression = "振り返る", reading = "ふりかえる"))

        val clozes = listOf(
            Triple("", 0, null as String?), Triple("abc", -1, null), Triple("昨日は食べた", 3, "食べた"), Triple("昨日は食べた", 3, null),
            Triple("昨日は食べた", 99, "食べた"), Triple("昨日は食べた", 4, "食べたいです"), Triple("昨日は食べた", 3, ""), Triple("a<b>&c", 1, "<b>"),
        )
        for ((i, c) in clozes.withIndex()) {
            val z = cloze(c.first, c.second, "食べる", "たべる", c.third)
            out["cloze/$i"] = "${z.sentence}|${z.prefix}|${z.body}|${z.bodyKana}|${z.suffix}"
            out["cloze/$i/markers"] = fill("{sentence}|{sentence-bold}|{cloze-prefix}|{cloze-body}|{cloze-body-kana}|{cloze-suffix}", r, z)
        }
        out["cloze/empty-expression"] = cloze("文章", 0, "", "", "x").let { "${it.prefix}|${it.body}|${it.bodyKana}|${it.suffix}" }
        out["cloze/no-reading"] = cloze("食べた", 0, "食べる", "", "食べた").bodyKana
        out["cloze/same-reading"] = cloze("たべた", 0, "たべる", "たべる", "たべた").bodyKana

        val pitchCases = listOf(
            "たべる" to listOf(PitchEntry("NHK", intArrayOf(2))),
            "さくら" to listOf(PitchEntry("A", intArrayOf(0)), PitchEntry("B", intArrayOf(1)), PitchEntry("C", intArrayOf(3))),
            "きょう" to listOf(PitchEntry("A", intArrayOf(1, 0))),
            "ちゃいろ" to listOf(PitchEntry("", intArrayOf(0))),
            "ガッコウ" to listOf(PitchEntry("A", intArrayOf(0))),
            "" to listOf(PitchEntry("A", intArrayOf(0))),
            "ひと" to listOf(PitchEntry("A", intArrayOf(2))),
            "あ" to emptyList(),
            "はな" to listOf(PitchEntry("Empty", intArrayOf())),
            "りょこう" to listOf(PitchEntry("<D>", intArrayOf(5, 1))),
        )
        for ((i, pc) in pitchCases.withIndex()) {
            for (rules in listOf("", "n", "v5", "adj-i", "aux-v", "vs-i adj-na")) {
                val x = result(reading = pc.first, pitches = pc.second, rules = rules)
                out["pitch/$i/$rules"] = fill(
                    "{pitch-accents}\n{pitch-accent-positions}\n{pitch-accent-categories}\n{pitch-accent-composite}\n{pitch-accent-graphs}\n{pitch-accent-graphs-jj}\n{morae}",
                    x,
                )
            }
        }

        val metaCases = listOf(
            "" to emptyList<GlossaryEntry>(), "v1 vt" to listOf(gloss("A", "x", "n  v1", "common  P1"), gloss("B", "y", "v1 <t>", "common")),
            "v5 vk vs vz adj-i adj-na n adv prt exp conj pref suf aux-v xyz  V1" to listOf(gloss("A", "x")),
            "  " to emptyList(), "動詞 « 否定 « 過去" to listOf(gloss("A", "x")),
        )
        for ((i, mc) in metaCases.withIndex()) {
            out["meta/$i"] = fill("{tags}|{part-of-speech}|{conjugation}|{dictionary}|{dictionary-alias}", result(rules = mc.first, glossaries = mc.second))
        }
        return out
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")

    @Test
    fun fieldFillingIsPinned() {
        val actual = snapshot().entries.joinToString("\n", postfix = "\n") { "${esc(it.key)}\t${esc(it.value)}" }
        File("build").mkdirs()
        File("build/card_fields.actual").writeText(actual, Charsets.UTF_8)
        val golden = javaClass.getResourceAsStream("/chimahon/mine/card_fields.golden")?.readBytes()?.toString(Charsets.UTF_8)
            ?: error("golden missing: copy build/card_fields.actual to src/test/resources/chimahon/mine/card_fields.golden")
        val g = golden.lines()
        val a = actual.lines()
        for (i in 0 until maxOf(g.size, a.size)) assertEquals(g.getOrNull(i), a.getOrNull(i), "line ${i + 1}")
        assertEquals(golden, actual)
    }

    @Test
    fun sentenceFuriganaWalksTheSentenceWithTheLookup() {
        val lookup: LookupSession = { text ->
            if (text.startsWith("食べた")) listOf(result(reading = "たべる", matched = "食べた")) else emptyList()
        }
        val html = fill("{sentence-furigana}", result(), cl, withSession = { it(lookup) })
        val plain = fill("{sentence-furigana-plain}", result(), cl, withSession = { it(lookup) })
        assertEquals("昨日は寿司を" + CardFields.buildFuriganaHtml("食べた", "たべる") + "&lt;んです&gt;&amp;そう。", html)
        assertEquals("昨日は寿司を" + CardFields.buildFuriganaPlain("食べた", "たべる") + "<んです>&そう。", plain)
    }
}
