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

    @Test fun aRemovedDictionaryFreesOnlyThisDevice() {
        val s = store("A", "B")
        val d = settings(s)
        s.remove("A")
        assertEquals(listOf("B"), view(s))
        val req = JSONObject()
        d.put(req)
        assertEquals("""[{"t":"B","l":"ja","on":true}]""", req.getJSONObject("settings").getJSONObject("shared.dict_order").getString("v"))
        assertEquals(DictOrder.EMPTY, DictOrder.of(emptyList()))
    }
}
