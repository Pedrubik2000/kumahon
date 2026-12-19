package chimahon.settings

import org.json.JSONObject

object SharedHome {
    const val KEY = "home_shared"

    data class Part(val locks: Map<Long, Long> = emptyMap(), val max: Map<Long, Int> = emptyMap())

    fun decode(value: Any?): Map<String, Part> = runCatching {
        val o = JSONObject(value as String)
        o.keys().asSequence().associateWith { d ->
            val p = o.getJSONObject(d)
            Part(p.optJSONObject("locks").longs(), p.optJSONObject("max").longs().mapValues { it.value.toInt() })
        }
    }.getOrDefault(emptyMap())

    fun mine(value: Any?, me: String): Part? = decode(value)[me]

    fun withMine(value: Any?, me: String, mine: Part): String = encode(decode(value) + (me to mine))

    fun othersLocks(value: Any?, me: String, now: Long): Map<Long, Long> =
        others(value, me).flatMap { it.locks.entries }.filter { it.value > now }
            .groupBy({ it.key }, { it.value }).mapValues { it.value.max() }

    fun othersMax(value: Any?, me: String): Map<Long, Int> =
        others(value, me).flatMap { it.max.entries }.groupBy({ it.key }, { it.value }).mapValues { it.value.max() }

    private fun others(value: Any?, me: String) = decode(value).filterKeys { it != me }.values

    private fun encode(all: Map<String, Part>): String = all.toSortedMap().entries.joinToString(",", "{", "}") { (d, p) ->
        "${JSONObject.quote(d)}:{\"locks\":${numbers(p.locks)},\"max\":${numbers(p.max)}}"
    }

    private fun numbers(m: Map<Long, Number>) = m.toSortedMap().entries.joinToString(",", "{", "}") { "\"${it.key}\":${it.value}" }

    private fun JSONObject?.longs(): Map<Long, Long> =
        this?.keys()?.asSequence()?.mapNotNull { k -> k.toLongOrNull()?.let { it to optLong(k) } }?.toMap().orEmpty()
}
