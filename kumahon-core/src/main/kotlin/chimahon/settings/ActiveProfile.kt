package chimahon.settings

import kumahub.settings.DictProfiles
import org.json.JSONArray
import org.json.JSONObject

object ActiveProfile {
    const val SETTINGS = "hdw_settings"
    const val NAME = "local.activeProfile"
    private const val JA = "ja"

    fun hdId(syncId: String) = if (syncId == DictProfiles.MAIN) JA else syncId

    fun syncId(hdId: String) = if (hdId == JA) DictProfiles.MAIN else hdId

    fun exchange(call: (String, String) -> String, mine: JSONObject = JSONObject()): JSONObject {
        val r = call(SETTINGS, JSONArray(listOf(mine.toString())).toString())
        if (r.isEmpty() || r.startsWith("!native-error:")) throw java.io.IOException("owner store: ${r.removePrefix("!native-error:")}")
        return JSONObject(r)
    }

    private fun entry(syncId: String, t: Long) = JSONObject().put(NAME, JSONObject().put("v", hdId(syncId)).put("t", t).put("by", "kumahon"))

    fun push(call: (String, String) -> String, syncId: String, now: Long): Long {
        exchange(call, entry(syncId, now))
        return now
    }

    fun follow(call: (String, String) -> String, current: String, seen: Long, known: (String) -> Boolean): Pair<String, Long>? {
        if (current.isBlank()) return null
        val e = exchange(call).optJSONObject(NAME)
        if (e == null) {
            exchange(call, entry(current, 0))
            return null
        }
        val t = e.optLong("t")
        val id = syncId(e.optString("v"))
        return if (t > seen && id.isNotBlank() && id != current && known(id)) id to t else null
    }
}
