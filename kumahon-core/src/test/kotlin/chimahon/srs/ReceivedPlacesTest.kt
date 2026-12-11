package chimahon.srs

import kumahub.srs.SyncProtocol
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ReceivedPlacesTest {
    private fun answer(device: String, key: String, page: Int, at: Long) = JSONObject().put(
        "progress",
        JSONObject().put(device, JSONObject().put("read", JSONObject().put(key, SyncProtocol.readPlace(1.0, page, null, at)))),
    )

    @Test fun `a received place is kept and survives a restart`(@TempDir dir: File): Unit {
        val file = File(dir, "kumasync/hub_places.json")
        ReceivedPlaces(file).apply {
            take(answer("PC", "al:5", 40, 1_700_000_000_000L))
            assertEquals(40, of("al:5")!!.getInt("page"))
        }
        val again = ReceivedPlaces(file)
        assertEquals(40, again.of("al:5")!!.getInt("page"))
        assertEquals(1_700_000_000_000L, again.of("al:5")!!.getLong("at"))
        assertNull(again.of("al:6"))
        assertNull(again.of(null))
    }

    @Test fun `an answer without progress keeps what we had`(@TempDir dir: File): Unit {
        val file = File(dir, "hub_places.json")
        val p = ReceivedPlaces(file)
        p.take(answer("PC", "t:x", 7, 1_700_000_000_000L))
        p.take(JSONObject())
        assertEquals(7, ReceivedPlaces(file).of("t:x")!!.getInt("page"))
    }

    @Test fun `the newest device wins and a broken file is empty`(@TempDir dir: File): Unit {
        val file = File(dir, "hub_places.json")
        val p = ReceivedPlaces(file)
        val progress = answer("PC", "t:x", 7, 1_700_000_000_000L).getJSONObject("progress")
            .put("Tab", answer("Tab", "t:x", 9, 1_700_000_001_000L).getJSONObject("progress").getJSONObject("Tab"))
        p.take(JSONObject().put("progress", progress))
        assertEquals(9, p.of("t:x")!!.getInt("page"))
        file.writeText("{not json")
        assertNull(ReceivedPlaces(file).of("t:x"))
    }
}
