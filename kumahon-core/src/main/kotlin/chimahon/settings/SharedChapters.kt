package chimahon.settings

import org.json.JSONObject

object SharedChapters {
    data class Title(
        val read: String = "",
        val pages: Map<Double, Int> = emptyMap(),
        val pick: String = "",
        val pickedAt: Long = 0,
    )

    fun ranges(numbers: Collection<Double>): String {
        val whole = numbers.filter { it >= 0 && it % 1.0 == 0.0 }.map { it.toInt() }.distinct().sorted()
        val parts = mutableListOf<String>()
        var start = -1
        var last = -1
        for (n in whole) {
            if (start >= 0 && n == last + 1) {
                last = n
                continue
            }
            if (start >= 0) parts += if (start == last) "$start" else "$start-$last"
            start = n
            last = n
        }
        if (start >= 0) parts += if (start == last) "$start" else "$start-$last"
        parts += numbers.filter { it >= 0 && it % 1.0 != 0.0 }.distinct().sorted().map { it.toString() }
        return parts.joinToString(",")
    }

    fun has(ranges: String, number: Double): Boolean = ranges.split(',').any { part ->
        val ends = part.split('-')
        when {
            part.isEmpty() -> false
            ends.size == 2 -> {
                val from = ends[0].toIntOrNull() ?: return@any false
                val to = ends[1].toIntOrNull() ?: return@any false
                number % 1.0 == 0.0 && number >= from && number <= to
            }
            else -> part.toDoubleOrNull() == number
        }
    }

    fun encode(titles: Map<Long, Title>): String = titles.toSortedMap().entries.joinToString(",", "{", "}") { (id, t) ->
        val pages = t.pages.toSortedMap().entries.joinToString(",", "{", "}") { "\"${it.key}\":${it.value}" }
        "\"$id\":{\"r\":${JSONObject.quote(t.read)},\"p\":$pages,\"k\":${JSONObject.quote(t.pick)},\"t\":${t.pickedAt}}"
    }

    fun decode(value: JSONObject?): Map<Long, Title> = value?.keys()?.asSequence()?.mapNotNull { key ->
        val id = key.toLongOrNull() ?: return@mapNotNull null
        val t = value.optJSONObject(key) ?: return@mapNotNull null
        val pages = t.optJSONObject("p")?.let { p ->
            p.keys().asSequence().mapNotNull { n -> n.toDoubleOrNull()?.let { it to p.optInt(n) } }.toMap()
        }.orEmpty()
        id to Title(t.optString("r"), pages, t.optString("k"), t.optLong("t"))
    }?.toMap().orEmpty()

    fun merged(parts: Collection<Map<Long, Title>>): Map<Long, List<Title>> =
        parts.flatMap { it.entries }.groupBy({ it.key }, { it.value })

    fun isRead(titles: List<Title>, number: Double) = titles.any { has(it.read, number) }

    fun page(titles: List<Title>, number: Double) = titles.maxOfOrNull { it.pages[number] ?: 0 } ?: 0

    fun pick(titles: List<Title>): Title? = titles.filter { it.pickedAt > 0 }.maxByOrNull { it.pickedAt }
}
