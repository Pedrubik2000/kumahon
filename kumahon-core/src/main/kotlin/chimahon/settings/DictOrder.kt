package chimahon.settings

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private val VERSION = Regex("""\s*\[[^\]]*\]\s*$""")

fun dictKey(t: String): String = t.replace(VERSION, "")

object DictOrder {
    const val KEY = "dict_order"
    const val EMPTY = "[]"
    const val LANG = "ja"

    data class Dict(val title: String, val lang: String = LANG, val enabled: Boolean = true, val hidden: Boolean = false, val id: String = title)

    private fun keyOf(d: Dict) = dictKey(d.title) to d.lang

    fun of(list: List<Dict>): String =
        JSONArray(list.filterNot { it.hidden }.map { JSONObject().put("t", it.title).put("l", it.lang).put("on", it.enabled) }).toString()

    fun parse(order: String?): List<Dict>? {
        val a = runCatching { JSONArray(order) }.getOrNull() ?: return null
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("t").isNotEmpty() }
            .map { Dict(it.optString("t"), it.optString("l"), it.optBoolean("on", true)) }
    }

    fun apply(list: List<Dict>, order: String?): List<Dict> {
        val wanted = runCatching { JSONArray(order) }.getOrNull() ?: return list
        val rank = HashMap<Pair<String, String>, Pair<Int, Boolean>>()
        for (i in 0 until wanted.length()) wanted.optJSONObject(i)?.let { o -> rank.putIfAbsent(dictKey(o.optString("t")) to o.optString("l"), i to o.optBoolean("on", true)) }
        val slots = list.indices.filter { !list[it].hidden && keyOf(list[it]) in rank }
        val firstSlot = HashMap<Pair<String, String>, Int>()
        for (i in slots) firstSlot.putIfAbsent(keyOf(list[i]), i)
        val sorted = slots.map { it to list[it] }.sortedBy { rank.getValue(keyOf(it.second)).first }
        val out = list.toMutableList()
        slots.forEachIndexed { k, at ->
            val (was, d) = sorted[k]
            out[at] = if (firstSlot[keyOf(d)] == was) d.copy(enabled = rank.getValue(keyOf(d)).second) else d
        }
        return out
    }

    fun missingFrom(list: List<Dict>, order: String?): List<Dict> {
        val have = list.map(::keyOf).toSet()
        val seen = HashSet<Pair<String, String>>()
        return parse(order).orEmpty().filter { keyOf(it) !in have && seen.add(keyOf(it)) }
    }

    fun outgoing(recorded: String?, all: List<Dict>): String {
        val local = all.filter { !it.hidden }.distinctBy(::keyOf)
        val mine = of(local)
        val base = parse(recorded) ?: return mine
        val merged = apply(base, mine)
        val known = base.map(::keyOf).toSet()
        val all = merged + local.filter { !it.hidden && keyOf(it) !in known }
        fun triples(l: List<Dict>) = l.map { Triple(dictKey(it.title), it.lang, it.enabled) }
        return if (triples(all) == triples(base)) recorded!! else of(all)
    }

    fun keepOneOn(list: List<Dict>, present: (Dict) -> Boolean): List<Dict> {
        val here = list.indices.filter { present(list[it]) }
        if (here.isEmpty() || here.any { list[it].enabled }) return list
        return list.toMutableList().also { it[here.first()] = it[here.first()].copy(enabled = true) }
    }
}

object DictTitles {
    fun of(dir: File): String? = runCatching { JSONObject(File(dir, "index.json").readText()).optString("title").takeIf { it.isNotEmpty() } }.getOrNull()

    fun of(roots: List<File>, folder: String): String? = roots.firstNotNullOfOrNull { of(File(it, folder)) }
}
