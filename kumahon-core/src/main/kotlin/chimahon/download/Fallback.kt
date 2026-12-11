package chimahon.download

fun canHold(volumes: Set<Int>?, missing: Set<Int>): Boolean =
    volumes == null || volumes.any { it in missing }

fun autoFallback(url: String, volumes: Set<Int>?, missing: Set<Int>): Boolean =
    !url.startsWith("magnet:") && volumes != null && canHold(volumes, missing) && missing.containsAll(volumes)

class Candidate(val source: Long, val url: String, val volumes: Set<Int>?)

class DeadLinkException(message: String, val gone: Boolean = false, val stalled: Boolean = false) :
    IllegalStateException(message)

typealias PackFiles = Pair<String, List<Pair<String, String>>>

interface PackLinks {
    suspend fun open(c: Candidate): PackFiles
    suspend fun dead(c: Candidate, e: DeadLinkException)
    suspend fun learn(c: Candidate, promised: Set<Int>)
    suspend fun status(text: String)
}

class Fallback(
    private val candidates: List<Candidate>,
    private val wanted: Set<Int>,
    private val links: PackLinks,
    private val log: (warn: Boolean, text: String) -> Unit = { _, _ -> },
) {
    data class Outcome(val missing: Set<Int>, val tried: List<Long>)

    suspend fun first(): Pair<Int, PackFiles> {
        val usable = candidates.indices.filter { i ->
            i == 0 || wanted.isEmpty() || candidates[i].let { autoFallback(it.url, it.volumes, wanted) }
        }
        usable.forEach { i ->
            val c = candidates[i]
            try {
                return i to links.open(c)
            } catch (e: DeadLinkException) {
                links.dead(c, e)
                if (i == usable.last()) throw e
                log(true, "Real-Debrid: dead link from source ${c.source}, trying the next")
                links.status("Dead link, trying the next source")
            }
        }
        error("No link")
    }

    suspend fun fill(first: Int, fetch: suspend (PackFiles) -> Unit, missingNow: () -> Set<Int>): Outcome {
        val tried = listOfNotNull(candidates.getOrNull(first)?.source).toMutableList()
        if (wanted.isEmpty()) return Outcome(emptySet(), tried)
        candidates.getOrNull(first)?.let { links.learn(it, it.volumes ?: wanted) }
        var missing = missingNow()
        for (c in candidates.drop(first + 1)) {
            if (missing.isEmpty()) break
            if (!autoFallback(c.url, c.volumes, missing)) {
                if (canHold(c.volumes, missing)) {
                    log(false, "Real-Debrid: source ${c.source} holds more than vol. ${missing.joinToString()}, not fetched without asking")
                }
                continue
            }
            log(true, "Real-Debrid: vol. ${missing.joinToString()} not in the link, trying source ${c.source}")
            links.status("Vol. ${missing.joinToString()} missing, trying the next source")
            val more = try {
                links.open(c)
            } catch (e: DeadLinkException) {
                links.dead(c, e)
                continue
            }
            tried += c.source
            fetch(more)
            links.learn(c, c.volumes ?: missing)
            missing = missingNow()
        }
        return Outcome(missing, tried)
    }
}
