package chimahon.settings

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldMatch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class DictProfilesTest {
    @TempDir lateinit var dir: File

    private fun d(t: String, on: Boolean = true) = DictOrder.Dict(t, enabled = on)
    private fun titles(l: List<DictOrder.Dict>) = l.map { it.title + if (it.enabled) "" else "-" }
    private fun ids(text: String?) = DictProfiles.live(text).map { it.id to it.name }
    private fun main(l: List<DictOrder.Dict>) = mapOf("main" to DictProfiles.Local("Main", l))

    @Test
    fun `a fresh device seeds main from its own list`() {
        val list = listOf(d("JPDB"), d("JMdict", on = false))
        val text = DictProfiles.outgoing(null, main(list))
        DictProfiles.order(text, "main") shouldBe DictOrder.of(list)
        ids(text) shouldBe listOf("main" to "Main")
        JSONArray(text).getJSONObject(0).keys().asSequence().toSet() shouldBe setOf("id", "name", "order")
    }

    @Test
    fun `nothing different sends the same text`() {
        val list = listOf(d("JMdict"), d("JPDB"))
        val text = DictProfiles.create(DictProfiles.outgoing(null, main(list)), "abc123abc123", "Reading", DictOrder.of(list.reversed()))
        val local = main(list) + ("abc123abc123" to DictProfiles.Local("Reading", list.reversed()))
        (DictProfiles.outgoing(text, local) === text) shouldBe true
        (DictProfiles.outgoing(text, main(list) + ("abc123abc123" to DictProfiles.Local("Reading", listOf(d("JPDB")))))  === text) shouldBe true
    }

    @Test
    fun `each profile keeps its own order and a local change reaches only its profile`() {
        val list = listOf(d("JMdict"), d("JPDB"))
        var text = DictProfiles.create(DictProfiles.outgoing(null, main(list)), "aaaaaaaaaaaa", "Reading", DictOrder.of(listOf(d("JPDB"), d("JMdict", on = false))))
        val local = main(list + d("Kanjium")) + ("aaaaaaaaaaaa" to DictProfiles.Local("Reading", listOf(d("JPDB"), d("JMdict", on = false), d("Kanjium"))))
        text = DictProfiles.outgoing(text, local)
        titles(DictOrder.parse(DictProfiles.order(text, "main"))!!) shouldBe listOf("JMdict", "JPDB", "Kanjium")
        titles(DictOrder.parse(DictProfiles.order(text, "aaaaaaaaaaaa"))!!) shouldBe listOf("JPDB", "JMdict-", "Kanjium")
    }

    @Test
    fun `a local rename a new local profile and a local delete travel`() {
        val list = listOf(d("A"))
        val base = DictProfiles.outgoing(null, main(list))
        val two = DictProfiles.outgoing(base, main(list) + ("bbbbbbbbbbbb" to DictProfiles.Local("Anime", list)))
        ids(two) shouldBe listOf("main" to "Main", "bbbbbbbbbbbb" to "Anime")
        val renamed = DictProfiles.outgoing(two, main(list) + ("bbbbbbbbbbbb" to DictProfiles.Local("Series", list)))
        ids(renamed) shouldBe listOf("main" to "Main", "bbbbbbbbbbbb" to "Series")
        val deleted = DictProfiles.outgoing(renamed, main(list))
        ids(deleted) shouldBe listOf("main" to "Main")
        DictProfiles.gone(deleted) shouldBe setOf("bbbbbbbbbbbb")
        ids(DictProfiles.outgoing(deleted, main(list) + ("bbbbbbbbbbbb" to DictProfiles.Local("Series", list)))) shouldBe listOf("main" to "Main")
    }

    @Test
    fun `two devices keep both profiles renames and tombstones`() {
        val base = DictProfiles.outgoing(null, main(listOf(d("JMdict"))))
        val tablet = DictProfiles.create(DictProfiles.create(base, "aaaaaaaaaaaa", "Novels", "[]"), "cccccccccccc", "Old", "[]")
        val phone = DictProfiles.create(base, "bbbbbbbbbbbb", "Anime", "[]")
        val phoneTook = DictProfiles.merge(phone, tablet)
        ids(phoneTook).map { it.first } shouldBe listOf("main", "aaaaaaaaaaaa", "cccccccccccc", "bbbbbbbbbbbb")
        val renamed = DictProfiles.delete(DictProfiles.rename(phoneTook, "aaaaaaaaaaaa", "Manga"), "cccccccccccc")!!
        val tabletTook = DictProfiles.merge(tablet, renamed)
        ids(tabletTook) shouldBe listOf("main" to "Main", "aaaaaaaaaaaa" to "Manga", "bbbbbbbbbbbb" to "Anime")
        (tabletTook === renamed) shouldBe true
        ids(DictProfiles.merge(renamed, tablet)).none { it.first == "cccccccccccc" } shouldBe true
        DictProfiles.active(tabletTook, "cccccccccccc") shouldBe "main"
        DictProfiles.active(tabletTook, "bbbbbbbbbbbb") shouldBe "bbbbbbbbbbbb"
        DictProfiles.active(tabletTook, null) shouldBe "main"
        (DictProfiles.delete(base, "main") === base) shouldBe true
    }

    @Test
    fun `an old device dict order becomes main`() {
        val text = DictProfiles.create(DictProfiles.outgoing(null, main(listOf(d("JMdict"), d("JPDB")))), "aaaaaaaaaaaa", "X", "[]")
        val old = DictOrder.of(listOf(d("JPDB"), d("JMdict", on = false)))
        val took = DictProfiles.takeMain(text, old)!!
        titles(DictOrder.apply(listOf(d("JMdict"), d("JPDB")), DictProfiles.order(took, "main"))) shouldBe listOf("JPDB", "JMdict-")
        ids(took).map { it.first } shouldBe listOf("main", "aaaaaaaaaaaa")
        (DictProfiles.takeMain(took, old) === took) shouldBe true
        ids(DictProfiles.takeMain(null, old)).map { it.first } shouldBe listOf("main")
    }

    @Test
    fun `a broken incoming value keeps mine`() {
        val mine = DictProfiles.create(DictProfiles.outgoing(null, main(listOf(d("JMdict")))), "aaaaaaaaaaaa", "Novels", "[]")
        listOf("garbage", "{}", """[{"name":"x"}]""", """[{"id":"main","name":"Main"},7]""").forEach { (DictProfiles.merge(mine, it) === mine) shouldBe true }
        DictProfiles.merge(null, "garbage") shouldBe "[]"
    }

    @Test
    fun `an id is twelve hex`() {
        DictProfiles.newId() shouldMatch Regex("[0-9a-f]{12}")
    }

    private fun entry(v: Any?, t: Long, by: String) = JSONObject().put("v", v).put("t", t).put("by", by)

    @Test
    fun `profiles from two devices are joined through the sync and the active choice is not a key`() {
        fun p(id: String, name: String) = """[{"id":"main","name":"Main","order":[]},{"id":"$id","name":"$name","order":[]}]"""
        val tab = KumahonSettings.sync(KumahonSettings.ANDROID, File(dir, "tab.json"), { "tab" }, { 1 })
        val phone = KumahonSettings.sync(KumahonSettings.ANDROID, File(dir, "phone.json"), { "phone" }, { 1 })
        val tabText = p("aaaaaaaaaaaa", "Novels")
        val phoneText = p("bbbbbbbbbbbb", "Anime")
        val tabOut = tab.outgoing(mapOf(DictProfiles.KEY to tabText))
        phone.outgoing(mapOf(DictProfiles.KEY to phoneText))
        var applied: Any? = null
        val changed = phone.incoming(JSONObject().put("shared.dict_profiles", tabOut.getJSONObject("shared.dict_profiles")), mapOf(DictProfiles.KEY to phoneText)) { applied = it[DictProfiles.KEY]; emptySet() }
        changed shouldBe setOf(DictProfiles.KEY)
        ids(applied as String).map { it.first } shouldBe listOf("main", "aaaaaaaaaaaa", "bbbbbbbbbbbb")
        tab.name("dict_profile_active") shouldBe null
        tab.name(DictProfiles.KEY) shouldBe "shared.dict_profiles"
    }
}
