package chimahon.settings

import io.kotest.matchers.shouldBe
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class DictOrderTest {
    @TempDir lateinit var dir: File

    private fun d(t: String, on: Boolean = true, hidden: Boolean = false, lang: String = "ja", id: String = t) = DictOrder.Dict(t, lang, on, hidden, id)
    private fun titles(l: List<DictOrder.Dict>) = l.map { it.title + if (it.enabled) "" else "-" }

    @Test
    fun `the order and the switches travel`() {
        val tablet = listOf(d("JMdict"), d("Shinmeikai"), d("JPDB"))
        val pc = listOf(d("JPDB"), d("JMdict", on = false), d("Shinmeikai"))
        titles(DictOrder.apply(pc, DictOrder.of(tablet))) shouldBe listOf("JMdict", "Shinmeikai", "JPDB")
        titles(DictOrder.apply(tablet, DictOrder.of(pc))) shouldBe listOf("JPDB", "JMdict-", "Shinmeikai")
    }

    @Test
    fun `a dictionary only here keeps its place`() {
        val tablet = listOf(d("JMdict"), d("Shinmeikai"), d("JPDB"))
        titles(DictOrder.apply(tablet, DictOrder.of(listOf(d("JMdict"))))) shouldBe listOf("JMdict", "Shinmeikai", "JPDB")
        val other = listOf(d("JPDB"), d("Daijirin"), d("JMdict"))
        titles(DictOrder.apply(other, DictOrder.of(tablet))) shouldBe listOf("JMdict", "Daijirin", "JPDB")
    }

    @Test
    fun `character dictionaries and bad input stay put`() {
        val list = listOf(d("JMdict"), d("Character Dictionary", hidden = true), d("JPDB"))
        DictOrder.apply(list, "not json") shouldBe list
        DictOrder.apply(list, null) shouldBe list
        titles(DictOrder.apply(list, """[{"t":"JPDB","l":"ja","on":true},{"t":"JMdict","l":"ja","on":true}]""")) shouldBe listOf("JPDB", "Character Dictionary", "JMdict")
        DictOrder.of(list) shouldBe """[{"t":"JMdict","l":"ja","on":true},{"t":"JPDB","l":"ja","on":true}]"""
    }

    @Test
    fun `the first of a title and language wins and on defaults to true`() {
        val list = listOf(d("A"), d("B"))
        titles(DictOrder.apply(list, """[{"t":"B","l":"ja"},{"t":"A","l":"ja","on":false},{"t":"B","l":"ja","on":false}]""")) shouldBe listOf("B", "A-")
        titles(DictOrder.apply(list, """[{"t":"B","l":"en"},{"t":"A","l":"ja"}]""")) shouldBe listOf("A", "B")
    }

    @Test
    fun `listed dictionaries absent here are reported once with their switch`() {
        val here = listOf(d("A"))
        DictOrder.missingFrom(here, """[{"t":"X","l":"ja","on":false},{"t":"A","l":"ja"},{"t":"X","l":"ja"},{"t":"Y","l":"ja"}]""") shouldBe listOf(d("X", on = false), d("Y"))
        titles(DictOrder.apply(here + DictOrder.missingFrom(here, """[{"t":"X","l":"ja"},{"t":"A","l":"ja"}]"""), """[{"t":"X","l":"ja"},{"t":"A","l":"ja"}]""")) shouldBe listOf("X", "A")
    }

    @Test
    fun `an empty list is the string brackets`() {
        DictOrder.of(emptyList()) shouldBe "[]"
    }


    @Test
    fun `an updated dictionary keeps its place and switch`() {
        val tablet = listOf(d("JMdict [2026-12-09]"), d("Jitendex.org [2026-11-23]", on = false))
        val pc = listOf(d("Jitendex.org [2026-10-03]"), d("JMdict [2026-12-08]"))
        titles(DictOrder.apply(pc, DictOrder.of(tablet))) shouldBe listOf("JMdict [2026-12-08]", "Jitendex.org [2026-10-03]-")
        dictKey("A [x] [2026-01-01] ") shouldBe "A [x]"
        dictKey("Plain") shouldBe "Plain"
        DictOrder.missingFrom(pc, DictOrder.of(tablet)) shouldBe emptyList()
    }

    @Test
    fun `two versions of one dictionary keep their own switches and the first one speaks for the key`() {
        val local = listOf(d("Jitendex.org [2026-10-03]", on = false), d("Jitendex.org [2026-11-23]"), d("B"))
        val back = DictOrder.apply(local, """[{"t":"B","l":"ja","on":true},{"t":"Jitendex.org [2026-11-23]","l":"ja","on":true}]""")
        titles(back) shouldBe listOf("B", "Jitendex.org [2026-10-03]", "Jitendex.org [2026-11-23]")
        val flipped = DictOrder.apply(local, """[{"t":"Jitendex.org [2026-11-23]","l":"ja","on":false}]""")
        titles(flipped) shouldBe listOf("Jitendex.org [2026-10-03]-", "Jitendex.org [2026-11-23]", "B")
        DictOrder.outgoing(null, local) shouldBe """[{"t":"Jitendex.org [2026-10-03]","l":"ja","on":false},{"t":"B","l":"ja","on":true}]"""
        val rec = """[{"t":"Jitendex.org [2026-10-03]","l":"ja","on":false},{"t":"B","l":"ja","on":true}]"""
        DictOrder.outgoing(rec, local) shouldBe rec
    }

    private val k = """[{"t":"A","l":"ja","on":true},{"t":"B","l":"ja","on":true},{"t":"C","l":"ja","on":true},{"t":"D","l":"ja","on":true}]"""

    @Test
    fun `devices holding different sets never re-stamp an unchanged list`() {
        val tablet = listOf(d("A"), d("B"))
        val pc = listOf(d("B"), d("C"))
        DictOrder.outgoing(k, tablet) shouldBe k
        DictOrder.outgoing(k, pc) shouldBe k
        val moved = DictOrder.outgoing(k, listOf(d("B"), d("A")))
        moved shouldBe """[{"t":"B","l":"ja","on":true},{"t":"A","l":"ja","on":true},{"t":"C","l":"ja","on":true},{"t":"D","l":"ja","on":true}]"""
        DictOrder.outgoing(moved, pc) shouldBe moved
        DictOrder.outgoing(moved, listOf(d("B"), d("A"))) shouldBe moved
        val off = DictOrder.outgoing(moved, listOf(d("B", on = false), d("C")))
        off shouldBe """[{"t":"B","l":"ja","on":false},{"t":"A","l":"ja","on":true},{"t":"C","l":"ja","on":true},{"t":"D","l":"ja","on":true}]"""
        DictOrder.outgoing(off, listOf(d("A"), d("D"))) shouldBe off
    }

    @Test
    fun `a text that means the same is returned as it came and a new local dictionary is appended`() {
        val other = """[{"on":true,"l":"ja","t":"A"},{"on":true,"l":"ja","t":"B"}]"""
        DictOrder.outgoing(other, listOf(d("A"), d("B"))) shouldBe other
        DictOrder.outgoing(other, listOf(d("A"), d("Z"), d("B"))) shouldBe """[{"t":"A","l":"ja","on":true},{"t":"B","l":"ja","on":true},{"t":"Z","l":"ja","on":true}]"""
        DictOrder.outgoing(null, listOf(d("A"))) shouldBe """[{"t":"A","l":"ja","on":true}]"""
        DictOrder.outgoing("[]", listOf(d("A"))) shouldBe """[{"t":"A","l":"ja","on":true}]"""
    }

    @Test
    fun `an order that would leave nothing on keeps the first present one on`() {
        val list = listOf(d("X", on = false), d("A", on = false), d("B", on = false))
        titles(DictOrder.keepOneOn(list) { it.title != "X" }) shouldBe listOf("X-", "A", "B-")
        titles(DictOrder.keepOneOn(listOf(d("A", on = false), d("B")), { true })) shouldBe listOf("A-", "B")
        DictOrder.keepOneOn(emptyList()) { true } shouldBe emptyList()
    }

    @Test
    fun `the title comes from index json and the folder stays the id`() {
        val a = File(dir, "term/Jitendex [old]").apply { mkdirs() }
        File(a, "index.json").writeText("""{"title":"Jitendex [new]","revision":"1"}""")
        DictTitles.of(listOf(File(dir, "frequency"), File(dir, "term")), "Jitendex [old]") shouldBe "Jitendex [new]"
        DictTitles.of(listOf(File(dir, "term")), "None") shouldBe null
        val here = listOf(d("Jitendex [new]", id = "Jitendex [old]"), d("B"))
        val out = DictOrder.apply(here, """[{"t":"B","l":"ja","on":true},{"t":"Jitendex [new]","l":"ja","on":false}]""")
        out.map { it.id } shouldBe listOf("B", "Jitendex [old]")
        out.map { it.enabled } shouldBe listOf(true, false)
        dictKey("Jitendex [new]") shouldBe "Jitendex"
    }

    private fun entry(v: Any?, t: Long, by: String) = JSONObject().put("v", v).put("t", t).put("by", by)

    private fun tie(mine: String, theirs: String, myDevice: String, theirDevice: String): Set<String> {
        val state = File(dir, "state.json").apply { writeText(JSONObject().put("shared.dict_order", entry(mine, 5, myDevice)).toString()) }
        val s = KumahonSettings.sync(KumahonSettings.ANDROID, state, { myDevice }, { 9 })
        return s.incoming(JSONObject().put("shared.dict_order", entry(theirs, 5, theirDevice)), mapOf(DictOrder.KEY to mine)) { emptySet() }
    }

    @Test
    fun `the string brackets lose a tie to a real order whatever the device names`() {
        val real = """[{"t":"A","l":"ja","on":true}]"""
        tie("[]", real, "zzz", "aaa") shouldBe setOf(DictOrder.KEY)
        tie(real, "[]", "aaa", "zzz") shouldBe emptySet()
    }

    @Test
    fun `a fresh device sends nothing while a real order wins`() {
        val s = KumahonSettings.sync(KumahonSettings.DESKTOP, File(dir, "fresh.json"), { "pc" }, { 9 }, mapOf(DictOrder.KEY to DictOrder.EMPTY))
        s.outgoing(mapOf(DictOrder.KEY to "[]")).length() shouldBe 0
        val real = """[{"t":"A","l":"ja","on":true}]"""
        s.incoming(JSONObject().put("shared.dict_order", entry(real, -1, "tablet")), mapOf(DictOrder.KEY to "[]")) { emptySet() } shouldBe setOf(DictOrder.KEY)
    }

    @Test
    fun `the key is the one kumapie uses`() {
        KumahonSettings.sync(KumahonSettings.DESKTOP, File(dir, "k.json"), { "pc" }).name(DictOrder.KEY) shouldBe "shared.dict_order"
    }
}
