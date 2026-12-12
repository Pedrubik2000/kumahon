package chimahon.settings

import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ActiveProfileTest {
    private val file = JSONObject()

    private val call: (String, String) -> String = { fn, args ->
        assertEquals(ActiveProfile.SETTINGS, fn)
        val theirs = JSONObject(JSONArray(args).getString(0))
        for (k in theirs.keys()) {
            val b = theirs.getJSONObject(k)
            val a = file.optJSONObject(k)
            if (a == null || b.getLong("t") > a.getLong("t")) file.put(k, b)
        }
        file.toString()
    }

    @Test fun mainIsJaAndOtherIdsPassThrough() {
        assertEquals("ja", ActiveProfile.hdId("main"))
        assertEquals("main", ActiveProfile.syncId("ja"))
        assertEquals("p2", ActiveProfile.hdId("p2"))
    }

    @Test fun aMissingEntryIsSeededWithoutTakingOver() {
        assertNull(ActiveProfile.follow(call, "main", 0) { true })
        assertEquals("ja", file.getJSONObject(ActiveProfile.NAME).getString("v"))
        assertEquals(0L, file.getJSONObject(ActiveProfile.NAME).getLong("t"))
    }

    @Test fun kumahonFollowsOnlyANewerKnownSwitch() {
        ActiveProfile.push(call, "main", 100)
        call(ActiveProfile.SETTINGS, JSONArray(listOf(JSONObject().put(ActiveProfile.NAME, JSONObject().put("v", "p2").put("t", 200).put("by", "kumapie")).toString())).toString())
        assertNull(ActiveProfile.follow(call, "main", 200) { true })
        assertNull(ActiveProfile.follow(call, "main", 100) { it == "main" })
        assertEquals("p2" to 200L, ActiveProfile.follow(call, "main", 100) { true })
    }
}
