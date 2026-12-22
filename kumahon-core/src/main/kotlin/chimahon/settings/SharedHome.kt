package chimahon.settings

import org.json.JSONArray
import org.json.JSONObject

object SharedHome {
    const val KEY = "home_shared"
    const val PREFIX = "$KEY."

    data class Part(
        val locks: Map<Long, Long> = emptyMap(),
        val max: Map<Long, Int> = emptyMap(),
        val done: Set<Long> = emptySet(),
        val unread: Set<Long> = emptySet(),
        val total: Map<Long, Int> = emptyMap(),
        val chapters: Map<Long, SharedChapters.Title> = emptyMap(),
    )

    fun key(device: String) = PREFIX + device

    fun encode(p: Part): String = "{\"locks\":${numbers(p.locks)},\"max\":${numbers(p.max)},\"done\":${ids(p.done)},\"unread\":${ids(p.unread)},\"total\":${numbers(p.total)}${if (p.chapters.isEmpty()) "" else ",\"chapters\":" + SharedChapters.encode(p.chapters)}}"

    fun decode(value: Any?): Part? = runCatching {
        val p = JSONObject(value as String)
        Part(
            p.optJSONObject("locks").longs(),
            p.optJSONObject("max").longs().mapValues { it.value.toInt() },
            p.optJSONArray("done").ids(),
            p.optJSONArray("unread").ids(),
            p.optJSONObject("total").longs().mapValues { it.value.toInt() },
            SharedChapters.decode(p.optJSONObject("chapters")),
        )
    }.getOrNull()

    fun locks(parts: Collection<Part>, now: Long): Map<Long, Long> =
        parts.flatMap { it.locks.entries }.filter { it.value > now }.groupBy({ it.key }, { it.value }).mapValues { it.value.max() }

    fun max(parts: Collection<Part>): Map<Long, Int> =
        parts.flatMap { it.max.entries }.groupBy({ it.key }, { it.value }).mapValues { it.value.max() }

    fun total(parts: Collection<Part>): Map<Long, Int> =
        parts.flatMap { it.total.entries }.groupBy({ it.key }, { it.value }).mapValues { it.value.max() }

    fun done(parts: Collection<Part>): Set<Long> = parts.flatMapTo(HashSet()) { it.done }

    fun unread(parts: Collection<Part>): Set<Long> = parts.flatMapTo(HashSet()) { it.unread }

    private fun numbers(m: Map<Long, Number>) = m.toSortedMap().entries.joinToString(",", "{", "}") { "\"${it.key}\":${it.value}" }

    private fun ids(s: Set<Long>) = s.sorted().joinToString(",", "[", "]")

    private fun JSONArray?.ids(): Set<Long> = this?.let { a -> (0 until a.length()).mapTo(HashSet()) { a.getLong(it) } }.orEmpty()

    private fun JSONObject?.longs(): Map<Long, Long> =
        this?.keys()?.asSequence()?.mapNotNull { k -> k.toLongOrNull()?.let { it to optLong(k) } }?.toMap().orEmpty()
}
