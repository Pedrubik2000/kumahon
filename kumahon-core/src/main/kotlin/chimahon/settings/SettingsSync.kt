package chimahon.settings

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class SettingsSync(
    private val keys: Set<String>,
    private val state: File,
    private val device: () -> String,
    private val now: () -> Long = System::currentTimeMillis,
    private val defaults: Map<String, Any?> = emptyMap(),
) {
    companion object {
        const val PART = "settings"
        private const val APP = "kumahon."
        val SHARED = mapOf("rd_token" to "shared.rd_token", "anilist_token" to "shared.anilist_token", DictOrder.KEY to "shared.dict_order", DictProfiles.KEY to "shared.dict_profiles")
        val ANKI = setOf("anki_deck", "anki_model", "anki_field_map", "anki_tags", "anki_dup_check", "anki_dup_scope", "anki_dup_action")
        val ANDROID = SHARED.keys + ANKI + setOf("rd_sources_order", "rd_sources_off")
        val DESKTOP = SHARED.keys
    }

    fun name(key: String): String? = if (key in keys) SHARED[key] ?: (APP + key) else null

    fun recorded(key: String): Any? = name(key)?.let { read()?.optJSONObject(it)?.opt("v") }

    fun reset(values: Map<String, Any?>, vararg keys: String) {
        val o = read() ?: JSONObject()
        for (k in keys) name(k)?.let { o.put(it, JSONObject().put("v", json(values[k])).put("t", -1L).put("by", device())) }
        write(o)
    }

    fun key(name: String): String? = keys.firstOrNull { name(it) == name }

    fun outgoing(values: Map<String, Any?>): JSONObject {
        val saved = read()
        val first = saved == null
        val old = saved ?: JSONObject()
        val names = (old.keys().asSequence().toList() + values.keys.mapNotNull(::name)).toSet().filter { key(it) != null }
        val out = JSONObject()
        for (n in names) {
            val v = json(values[key(n)])
            val was = old.optJSONObject(n)
            if (was == null && key(n) in defaults && same(v, json(defaults[key(n)]))) continue
            out.put(n, if (was != null && same(was.opt("v"), v)) was else JSONObject().put("v", v).put("t", if (first) -1L else now()).put("by", device()))
        }
        write(out)
        return out
    }

    fun incoming(theirs: JSONObject?, values: Map<String, Any?>, apply: (Map<String, Any?>) -> Set<String> = { emptySet() }): Set<String> {
        if (theirs == null || theirs.length() == 0) return emptySet()
        val mine = if (!state.exists()) JSONObject() else read() ?: return emptySet()
        val changes = LinkedHashMap<String, Any?>()
        val taken = LinkedHashMap<String, JSONObject>()
        for (n in theirs.keys()) {
            val k = key(n) ?: continue
            val e = theirs.optJSONObject(n) ?: continue
            val m = mine.optJSONObject(n)
            if (m != null && !newer(e, m, n)) continue
            val have = values[k]
            val v = decode(e.opt("v")).let { if (k == DictProfiles.KEY && it is String) DictProfiles.merge(have as? String, it) else it }
            if (!same(json(have), json(v))) {
                if (!fits(have, v)) continue
                changes[k] = v
            }
            taken[k] = e
        }
        val failed = if (changes.isEmpty()) emptySet() else apply(changes)
        for ((k, e) in taken) if (k !in failed) mine.put(name(k)!!, e)
        write(mine)
        return changes.keys - failed
    }

    private fun read() = runCatching { JSONObject(state.readText()) }.getOrNull()

    private fun write(o: JSONObject) {
        state.parentFile?.mkdirs()
        val part = File(state.path + ".part")
        part.writeText(o.toString())
        Files.move(part.toPath(), state.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun newer(a: JSONObject, b: JSONObject, name: String): Boolean {
        if (a.optLong("t") != b.optLong("t")) return a.optLong("t") > b.optLong("t")
        if (blank(a, name) != blank(b, name)) return blank(b, name)
        return a.optString("by") > b.optString("by")
    }

    private fun blank(e: JSONObject, name: String) = when (val v = e.opt("v")) {
        null, JSONObject.NULL -> true
        is String -> v.isEmpty() || v == "[]"
        is JSONArray -> v.length() == 0
        else -> false
    } || key(name)?.let { it in defaults && same(e.opt("v"), json(defaults[it])) } == true

    private fun json(v: Any?): Any = when (v) {
        null, JSONObject.NULL -> JSONObject.NULL
        is Collection<*> -> JSONArray(v.toList())
        else -> v
    }

    private fun decode(v: Any?): Any? = when (v) {
        null, JSONObject.NULL -> null
        is JSONArray -> List(v.length()) { v.get(it) }
        else -> v
    }

    private fun same(a: Any?, b: Any?) = JSONArray().put(a ?: JSONObject.NULL).toString() == JSONArray().put(b ?: JSONObject.NULL).toString()

    private fun fits(have: Any?, v: Any?) = when (v) {
        null -> true
        is Boolean -> have == null || have is Boolean
        is String -> have == null || have is String
        is Number -> have == null || have is Number
        is List<*> -> have == null || have is List<*>
        else -> false
    }
}
