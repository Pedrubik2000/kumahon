package kumahon.desktop

import chimahon.settings.DictOrder
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class DictSyncTest {
    @TempDir lateinit var dir: File

    private fun store(vararg names: String): DictionaryStore {
        val root = File(dir, "dictionaries")
        for (n in names) File(root, "term/$n").mkdirs()
        if (names.isNotEmpty()) File(root, "order.json").writeText("{\"dictionaryOrder\":[${names.joinToString(",") { "\"$it\"" }}],\"disabled\":[]}")
        return DictionaryStore(root)
    }

    private fun settings(s: DictionaryStore, clock: Long = 100) = DesktopSettings(File(dir, "data").apply { mkdirs() }, { "pc" }, { clock }, s)

    private fun answer(v: String, t: Long = 5, by: String = "tablet") =
        JSONObject().put("settings", JSONObject().put("shared.dict_order", JSONObject().put("v", v).put("t", t).put("by", by)))

    private fun view(s: DictionaryStore) = s.entries().map { it.name + (if (it.missing) "?" else "") + (if (it.enabled) "" else "-") }

    @Test fun theTabletOrderAndSwitchesLandOnThePcAndAbsentOnesShowAsMissing() {
        val s = store("A", "B", "C")
        val d = settings(s)
        d.take(answer("""[{"t":"C","l":"ja","on":true},{"t":"A","l":"ja","on":false},{"t":"X","l":"ja","on":true}]"""))
        assertEquals(listOf("C", "B", "A-", "X?"), view(s))
        assertTrue(File(dir, "dictionaries/order.json").readText().contains("\"X\""))
    }

    @Test fun thePcSendsItsOrderBackAsTheSameString() {
        val s = store("A", "B")
        val d = settings(s)
        d.take(answer("""[{"t":"B","l":"ja","on":false},{"t":"A","l":"ja","on":true}]"""))
        val req = JSONObject()
        d.put(req)
        val v = req.getJSONObject("settings").getJSONObject("shared.dict_order").getString("v")
        assertEquals("""[{"t":"B","l":"ja","on":false},{"t":"A","l":"ja","on":true}]""", v)
    }

    @Test fun aSwitchOnThePcTravels() {
        val s = store("A", "B")
        val d = settings(s)
        s.setEnabled("B", false)
        val req = JSONObject()
        d.put(req)
        assertEquals("""[{"t":"A","l":"ja","on":true},{"t":"B","l":"ja","on":false}]""", req.getJSONObject("settings").getJSONObject("shared.dict_order").getString("v"))
    }

    @Test fun aFreshPcSendsNothingAndTakesTheTabletOrder() {
        val s = store()
        val d = settings(s)
        val req = JSONObject()
        d.put(req)
        assertFalse(req.getJSONObject("settings").has("shared.dict_order"))
        d.take(answer("""[{"t":"A","l":"ja","on":true},{"t":"B","l":"ja","on":false}]""", t = -1))
        assertEquals(listOf("A?", "B?-"), view(s))
    }

    @Test fun aNewerPcOrderBeatsAnOlderTabletOne() {
        val s = store("A", "B")
        val d = settings(s, clock = 500)
        d.take(answer("""[{"t":"B","l":"ja","on":true},{"t":"A","l":"ja","on":true}]""", t = 100))
        assertEquals(listOf("B", "A"), view(s))
        s.setOrder(listOf("A", "B"))
        val req = JSONObject()
        d.put(req)
        d.take(answer("""[{"t":"B","l":"ja","on":true},{"t":"A","l":"ja","on":true}]""", t = 300))
        assertEquals(listOf("A", "B"), view(s))
    }

    private fun sentValue(d: DesktopSettings): Pair<String, Long> {
        val req = JSONObject()
        d.put(req)
        val e = req.getJSONObject("settings").getJSONObject("shared.dict_order")
        return e.getString("v") to e.getLong("t")
    }

    @Test fun aRemovedDictionaryFreesOnlyThisDevice() {
        val s = store("A", "B")
        val d = settings(s)
        val k = """[{"t":"A","l":"ja","on":true},{"t":"B","l":"ja","on":true}]"""
        d.take(answer(k))
        s.remove("A")
        assertEquals(listOf("B"), view(s))
        assertEquals(k, sentValue(d).first)
    }

    @Test fun devicesWithDifferentSetsSettleAfterOneExchange() {
        val s = store("B", "C")
        var now = 100L
        val d = DesktopSettings(File(dir, "data").apply { mkdirs() }, { "pc" }, { now }, s)
        val k = """[{"t":"A","l":"ja","on":true},{"t":"B","l":"ja","on":true},{"t":"C","l":"ja","on":true},{"t":"D","l":"ja","on":true}]"""
        d.take(answer(k, t = 50))
        val first = sentValue(d)
        now = 900
        d.take(answer(k, t = 50))
        d.take(answer(k, t = 50))
        assertEquals(first, sentValue(d))
        assertEquals(k, first.first)
        assertEquals(listOf("A?", "B", "C", "D?"), view(s))
    }

    @Test fun theIndexTitleNotTheFolderTravels() {
        val s = store("Jit [old]", "B")
        File(dir, "dictionaries/term/Jit [old]/index.json").writeText("""{"title":"Jit [new]"}""")
        val d = settings(s)
        assertEquals("""[{"t":"Jit [new]","l":"ja","on":true},{"t":"B","l":"ja","on":true}]""", sentValue(d).first)
        d.take(answer("""[{"t":"B","l":"ja","on":true},{"t":"Jit [new]","l":"ja","on":false}]"""))
        assertEquals(listOf("B", "Jit [old]-"), view(s))
    }

    @Test fun anAllOffListKeepsTheFirstPresentOneOn() {
        val s = store("A", "B")
        val d = settings(s)
        d.take(answer("""[{"t":"X","l":"ja","on":false},{"t":"B","l":"ja","on":false},{"t":"A","l":"ja","on":false}]"""))
        assertEquals(listOf("X?-", "B", "A-"), view(s))
    }

    @Test fun theLastEnabledOneCannotBeSwitchedOff() {
        val s = store("A", "B")
        assertTrue(s.setEnabled("A", false))
        assertFalse(s.setEnabled("B", false))
        assertEquals(listOf("A-", "B"), view(s))
        s.remove("B")
        assertEquals(listOf("A"), view(s))
    }

    private fun profilesAnswer(text: String, t: Long = 5) =
        JSONObject().put("settings", JSONObject().put("shared.dict_profiles", JSONObject().put("v", text).put("t", t).put("by", "tablet")))

    @Test fun profilesCreateRenameAndDeleteTravelAndTheActiveOneIsKept() {
        val s = store("A", "B")
        val d = settings(s)
        d.take(profilesAnswer("""[{"id":"main","name":"Main","order":[{"t":"A","l":"ja","on":true},{"t":"B","l":"ja","on":true}]},{"id":"aaaaaaaaaaaa","name":"Novels","order":[{"t":"B","l":"ja","on":true},{"t":"A","l":"ja","on":false}]}]"""))
        assertEquals(listOf("main" to "Main", "aaaaaaaaaaaa" to "Novels"), s.profiles())
        assertEquals(listOf("B", "A-"), s.entriesOf("aaaaaaaaaaaa").map { it.name + (if (it.enabled) "" else "-") })
        s.setActive("aaaaaaaaaaaa")
        assertEquals("aaaaaaaaaaaa", DictionaryStore(File(dir, "dictionaries")).activeId())
        assertEquals(listOf("B", "A-"), view(s))
        d.take(profilesAnswer("""[{"id":"main","name":"Main","order":[]},{"id":"aaaaaaaaaaaa","name":"Series","order":[{"t":"B","l":"ja","on":true},{"t":"A","l":"ja","on":true}]}]""", t = 9))
        assertEquals(listOf("main" to "Main", "aaaaaaaaaaaa" to "Series"), s.profiles())
        assertEquals("aaaaaaaaaaaa", s.activeId())
        d.take(profilesAnswer("""[{"id":"main","name":"Main","order":[]},{"id":"aaaaaaaaaaaa","gone":true}]""", t = 12))
        assertEquals(listOf("main" to "Main"), s.profiles())
        assertEquals("main", s.activeId())
        val req = JSONObject()
        d.put(req)
        assertFalse(req.getJSONObject("settings").keys().asSequence().any { it.contains("active") })
    }

    @Test fun anOldClientDictOrderGoesToMainOnly() {
        val s = store("A", "B")
        s.createProfile("aaaaaaaaaaaa", "Novels")
        s.setProfileState("aaaaaaaaaaaa", listOf("A", "B"), emptySet())
        s.setActive("aaaaaaaaaaaa")
        val d = settings(s)
        d.take(answer("""[{"t":"B","l":"ja","on":true},{"t":"A","l":"ja","on":false}]"""))
        assertEquals(listOf("B", "A-"), s.entriesOf("main").map { it.name + (if (it.enabled) "" else "-") })
        assertEquals(listOf("A", "B"), s.entriesOf("aaaaaaaaaaaa").map { it.name })
        assertEquals("aaaaaaaaaaaa", s.activeId())
    }

    @Test fun theSentProfilesListHoldsEveryProfileAndMainStaysShared() {
        val s = store("A", "B")
        s.createProfile("aaaaaaaaaaaa", "Novels")
        s.setProfileState("aaaaaaaaaaaa", listOf("B", "A"), emptySet())
        val req = JSONObject()
        settings(s).put(req)
        val st = req.getJSONObject("settings")
        val list = org.json.JSONArray(st.getJSONObject("shared.dict_profiles").getString("v"))
        assertEquals(listOf("main", "aaaaaaaaaaaa"), (0 until list.length()).map { list.getJSONObject(it).getString("id") })
        assertEquals("""[{"t":"A","l":"ja","on":true},{"t":"B","l":"ja","on":true}]""", st.getJSONObject("shared.dict_order").getString("v"))
    }

    @Test fun anUnreadableOrderFileSendsNothingNewAndTakesNothing() {
        val s = store("A", "B")
        val d = settings(s)
        d.take(profilesAnswer("""[{"id":"main","name":"Main","order":[]},{"id":"aaaaaaaaaaaa","name":"Novels","order":[]}]"""))
        val first = JSONObject().also { d.put(it) }.getJSONObject("settings").getJSONObject("shared.dict_profiles").getString("v")
        File(dir, "dictionaries/order.json").writeText("{broken")
        val sent = JSONObject().also { d.put(it) }.getJSONObject("settings")
        assertEquals(first, sent.getJSONObject("shared.dict_profiles").getString("v"))
        assertFalse(sent.getJSONObject("shared.dict_profiles").getString("v").contains("gone"))
        assertTrue(d.take(profilesAnswer("""[{"id":"main","name":"Main","order":[]},{"id":"bbbbbbbbbbbb","name":"New","order":[]}]""", t = 9)).isEmpty())
        assertEquals("{broken", File(dir, "dictionaries/order.json").readText())
    }

    @Test fun theOpenPickerFollowsAProfileThatArrivesBySync(): Unit = kotlinx.coroutines.runBlocking {
        val s = store("A", "B")
        val m = DictionariesModel(s, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)) { emptyList() }
        assertEquals(1, m.profiles.size)
        settings(s).take(profilesAnswer("""[{"id":"main","name":"Main","order":[]},{"id":"aaaaaaaaaaaa","name":"Novels","order":[]}]"""))
        assertEquals(listOf("main" to "Main", "aaaaaaaaaaaa" to "Novels"), m.profiles)
    }
}
