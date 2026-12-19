package chimahon.srs

import kumahub.srs.SyncProtocol
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ReceivedPlacesTest {
    private val t = 1_700_000_000_000L

    private fun part(device: String, key: String, page: Int, pages: Int?, at: Long) =
        JSONObject().put(device, JSONObject().put("read", JSONObject().put(key, SyncProtocol.readPlace(1.0, page, pages, at))))

    private fun answer(vararg parts: JSONObject) = JSONObject().put("progress", JSONObject().also { p -> parts.forEach { o -> o.keys().forEach { k -> p.put(k, o.get(k)) } } })

    @Test fun `a received place is kept and survives a restart`(@TempDir dir: File): Unit {
        val file = File(dir, "kumasync/hub_places.json")
        ReceivedPlaces(file).apply {
            take(answer(part("PC", "al:5", 40, 100, t)), "Tab")
            assertEquals(40, of("al:5")!!.getInt("page"))
        }
        val again = ReceivedPlaces(file)
        assertEquals(40, again.of("al:5")!!.getInt("page"))
        assertEquals(t, again.of("al:5")!!.getLong("at"))
        assertNull(again.of("al:6"))
        assertNull(again.of(null))
    }

    @Test fun `an answer without progress keeps what we had`(@TempDir dir: File): Unit {
        val file = File(dir, "hub_places.json")
        val p = ReceivedPlaces(file)
        p.take(answer(part("PC", "t:x", 7, 50, t)), "Tab")
        p.take(JSONObject(), "Tab")
        assertEquals(7, ReceivedPlaces(file).of("t:x")!!.getInt("page"))
    }

    @Test fun `the newest device wins and a broken file is empty`(@TempDir dir: File): Unit {
        val file = File(dir, "hub_places.json")
        val p = ReceivedPlaces(file)
        p.take(answer(part("PC", "t:x", 7, 50, t), part("Laptop", "t:x", 9, 50, t + 1000)), "Tab")
        assertEquals(9, p.of("t:x")!!.getInt("page"))
        file.writeText("{not json")
        assertNull(ReceivedPlaces(file).of("t:x"))
    }

    @Test fun `this devices own echoed places are dropped`(@TempDir dir: File): Unit {
        val p = ReceivedPlaces(File(dir, "hub_places.json"))
        p.take(answer(part("kumahon Tab", "t:x", 70, 100, t + 5000), part("PC", "t:x", 7, 100, t)), "kumahon Tab")
        assertEquals(7, p.of("t:x")!!.getInt("page"))
        p.take(answer(part("kumahon Tab", "t:y", 3, 100, t)), "kumahon Tab")
        assertNull(p.of("t:y"))
    }

    @Test fun `places without a page count are dropped`(@TempDir dir: File): Unit {
        val p = ReceivedPlaces(File(dir, "hub_places.json"))
        p.take(answer(part("Phone", "t:x", 70, null, t + 5000), part("PC", "t:x", 7, 100, t)), "Tab")
        assertEquals(7, p.of("t:x")!!.getInt("page"))
        p.take(answer(part("Phone", "t:z", 3, null, t)), "Tab")
        assertNull(p.of("t:z"))
    }

    @Test fun `a claimed place is remembered across a restart and new places keep it`(@TempDir dir: File): Unit {
        val file = File(dir, "hub_places.json")
        val p = ReceivedPlaces(file)
        assertEquals(0L, p.applied("al:5", 1.0))
        p.claim("al:5", 1.0, t)
        p.take(answer(part("PC", "al:5", 40, 100, t)), "Tab")
        val again = ReceivedPlaces(file)
        assertEquals(t, again.applied("al:5", 1.0))
        assertEquals(0L, again.applied("al:5", 2.0))
        assertEquals(40, again.of("al:5")!!.getInt("page"))
    }

    @Test fun `a failed write does not throw`(@TempDir dir: File): Unit {
        val blocked = File(dir, "blocked").also { it.writeText("x") }
        val logged = mutableListOf<String>()
        val p = ReceivedPlaces(File(blocked, "hub_places.json")) { logged += it }
        p.take(answer(part("PC", "t:x", 7, 50, t)), "Tab")
        assertEquals(1, logged.size)
        assertEquals(7, p.of("t:x")!!.getInt("page"))
    }

    @Test fun `a place with no page count still gives the time it was read`(@TempDir dir: File): Unit {
        val file = File(dir, "kumasync/hub_places.json")
        ReceivedPlaces(file).take(answer(part("Tab", "al:7", 12, null, t), part("PC", "al:7", 3, null, t - 5000)), "Phone")
        val again = ReceivedPlaces(file)
        assertNull(again.of("al:7"))
        assertEquals(t, again.readAt("al:7"))
        assertNull(again.readAt("al:8"))
    }
}
