package chimahon.settings

import org.json.JSONArray
import org.json.JSONObject

object DictOrder {
    const val KEY = "dict_order"
    const val EMPTY = "[]"
    const val LANG = "ja"

    data class Dict(val title: String, val lang: String = LANG, val enabled: Boolean = true, val hidden: Boolean = false)

    fun of(list: List<Dict>): String =
        JSONArray(list.filterNot { it.hidden }.map { JSONObject().put("t", it.title).put("l", it.lang).put("on", it.enabled) }).toString()

    fun apply(list: List<Dict>, order: String?): List<Dict> {
        val wanted = runCatching { JSONArray(order) }.getOrNull() ?: return list
        val rank = HashMap<Pair<String, String>, Pair<Int, Boolean>>()
        for (i in 0 until wanted.length()) wanted.optJSONObject(i)?.let { o -> rank.putIfAbsent(o.optString("t") to o.optString("l"), i to o.optBoolean("on", true)) }
        fun keyOf(d: Dict) = d.title to d.lang
        val slots = list.indices.filter { !list[it].hidden && keyOf(list[it]) in rank }
        val sorted = slots.map { list[it] }.sortedBy { rank.getValue(keyOf(it)).first }
        val out = list.toMutableList()
        slots.forEachIndexed { k, at -> out[at] = sorted[k].let { d -> d.copy(enabled = rank.getValue(keyOf(d)).second) } }
        return out
    }

    fun missingFrom(list: List<Dict>, order: String?): List<Dict> {
        val wanted = runCatching { JSONArray(order) }.getOrNull() ?: return emptyList()
        val have = list.map { it.title to it.lang }.toSet()
        val seen = HashSet<Pair<String, String>>()
        return (0 until wanted.length()).mapNotNull { wanted.optJSONObject(it) }
            .filter { o -> o.optString("t").isNotEmpty() && (o.optString("t") to o.optString("l")) !in have && seen.add(o.optString("t") to o.optString("l")) }
            .map { Dict(it.optString("t"), it.optString("l"), it.optBoolean("on", true)) }
    }
}
