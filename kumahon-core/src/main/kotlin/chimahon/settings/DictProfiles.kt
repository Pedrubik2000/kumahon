package chimahon.settings

import org.json.JSONArray
import org.json.JSONObject

object DictProfiles {
    const val KEY = "dict_profiles"
    const val MAIN = "main"

    data class Profile(val id: String, val name: String, val order: String)
    data class Local(val name: String, val dicts: List<DictOrder.Dict>)

    private fun entries(text: String?): List<JSONObject> =
        runCatching { JSONArray(text) }.getOrNull()?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()

    private val JSONObject.id get() = optString("id")
    private val JSONObject.gone get() = optBoolean("gone")

    private fun entry(id: String, name: String, order: String?) =
        JSONObject().put("id", id).put("name", name).put("order", runCatching { JSONArray(order) }.getOrDefault(JSONArray()))

    private fun tomb(id: String) = JSONObject().put("id", id).put("gone", true)

    fun live(text: String?): List<Profile> = entries(text).filter { !it.gone && it.id.isNotBlank() }.distinctBy { it.id }
        .map { Profile(it.id, it.optString("name"), it.optJSONArray("order")?.toString() ?: "[]") }.sortedBy { it.id != MAIN }

    fun gone(text: String?): Set<String> = entries(text).filter { it.gone }.map { it.id }.toSet()

    fun order(text: String?, id: String): String? = live(text).firstOrNull { it.id == id }?.order

    fun active(text: String?, wanted: String?): String = wanted?.takeIf { w -> live(text).any { it.id == w } } ?: MAIN

    fun newId(): String = java.util.UUID.randomUUID().toString().replace("-", "").take(12)

    fun outgoing(recorded: String?, local: Map<String, Local>): String {
        val old = entries(recorded)
        val main = local[MAIN]
        val seeded = if (old.any { it.id == MAIN && !it.gone }) old else listOf(entry(MAIN, "Main", main?.let { DictOrder.outgoing(null, it.dicts) })) + old
        val out = seeded.map { e ->
            if (e.gone) return@map e
            val lo = local[e.id]
            if (lo == null) return@map if (e.id == MAIN) e else tomb(e.id)
            val was = e.optJSONArray("order")?.toString()
            val now = DictOrder.outgoing(was, lo.dicts)
            val name = if (e.id == MAIN) e.optString("name") else lo.name
            if (now == was && name == e.optString("name")) e else JSONObject(e.toString()).put("order", JSONArray(now)).put("name", name)
        }
        val known = seeded.map { it.id }.toSet()
        val added = local.filterKeys { it !in known }.map { (id, lo) -> entry(id, lo.name, DictOrder.outgoing(null, lo.dicts)) }
        val same = recorded != null && seeded === old && added.isEmpty() && out.indices.all { out[it] === old[it] }
        return if (same) recorded!! else JSONArray(out + added).toString()
    }

    private fun put(text: String?, entry: JSONObject): String {
        val e = entries(text).toMutableList()
        val i = e.indexOfFirst { it.id == entry.id }
        if (i >= 0) e[i] = entry else if (entry.id == MAIN) e.add(0, entry) else e += entry
        return JSONArray(e).toString()
    }

    fun create(text: String?, id: String, name: String, order: String) = put(text, entry(id, name, order))

    fun rename(text: String?, id: String, name: String): String? =
        entries(text).firstOrNull { it.id == id && !it.gone }?.let { put(text, JSONObject(it.toString()).put("name", name)) } ?: text

    fun delete(text: String?, id: String): String? = if (id == MAIN) text else put(text, tomb(id))

    fun takeMain(text: String?, order: String): String? {
        val main = entries(text).firstOrNull { it.id == MAIN && !it.gone }
        if (main != null && same(main.optJSONArray("order")?.toString(), order)) return text
        return put(text, (main?.let { JSONObject(it.toString()) } ?: entry(MAIN, "Main", null)).put("order", runCatching { JSONArray(order) }.getOrDefault(JSONArray())))
    }

    private fun same(a: String?, b: String?): Boolean {
        fun keys(s: String?) = entries(s).map { Triple(dictKey(it.optString("t")), it.optString("l"), it.optBoolean("on", true)) }
        return keys(a) == keys(b)
    }

    fun merge(mine: String?, theirs: String): String {
        val they = entries(theirs)
        val whole = runCatching { JSONArray(theirs).length() }.getOrNull()
        if (whole == null || whole != they.size || they.any { it.id.isBlank() }) return mine ?: "[]"
        val m = entries(mine)
        val gone = (they + m).filter { it.gone }.map { it.id }.toSet()
        val ids = they.map { it.id }.toSet()
        val out = they.map { if (it.id in gone && !it.gone) tomb(it.id) else it } +
            m.filter { it.id !in ids }.map { if (it.id in gone && !it.gone) tomb(it.id) else it }
        return if (out.size == they.size && out.indices.all { out[it] === they[it] }) theirs else JSONArray(out).toString()
    }
}
