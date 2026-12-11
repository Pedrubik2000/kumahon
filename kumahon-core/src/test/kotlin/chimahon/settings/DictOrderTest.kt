package chimahon.settings

import io.kotest.matchers.shouldBe
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class DictOrderTest {
    @TempDir lateinit var dir: File

    private fun d(t: String, on: Boolean = true, hidden: Boolean = false, lang: String = "ja") = DictOrder.Dict(t, lang, on, hidden)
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

    private fun entry(v: Any?, t: Long, by: String) = JSONObject().put("v", v).put("t", t).put("by", by)

    private fun tie(mine: String, theirs: String, myDevice: String, theirDevice: String): Set<String> {
        val state = File(dir, "state.json").apply { writeText(JSONObject().put("shared.dict_order", entry(mine, 5, myDevice)).toString()) }
        val s = SettingsSync(SettingsSync.ANDROID, state, { myDevice }, { 9 })
        return s.incoming(JSONObject().put("shared.dict_order", entry(theirs, 5, theirDevice)), mapOf(DictOrder.KEY to mine))
    }

    @Test
    fun `the string brackets lose a tie to a real order whatever the device names`() {
        val real = """[{"t":"A","l":"ja","on":true}]"""
        tie("[]", real, "zzz", "aaa") shouldBe setOf(DictOrder.KEY)
        tie(real, "[]", "aaa", "zzz") shouldBe emptySet()
    }

    @Test
    fun `a fresh device sends nothing while a real order wins`() {
        val s = SettingsSync(SettingsSync.DESKTOP, File(dir, "fresh.json"), { "pc" }, { 9 }, mapOf(DictOrder.KEY to DictOrder.EMPTY))
        s.outgoing(mapOf(DictOrder.KEY to "[]")).length() shouldBe 0
        val real = """[{"t":"A","l":"ja","on":true}]"""
        s.incoming(JSONObject().put("shared.dict_order", entry(real, -1, "tablet")), mapOf(DictOrder.KEY to "[]")) shouldBe setOf(DictOrder.KEY)
    }

    @Test
    fun `the key is the one kumapie uses`() {
        SettingsSync(SettingsSync.DESKTOP, File(dir, "k.json"), { "pc" }).name(DictOrder.KEY) shouldBe "shared.dict_order"
    }
}
