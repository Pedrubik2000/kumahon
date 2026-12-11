package chimahon.anilist

import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.days

object VolumeCountsLogic {

    @Serializable
    data class Known(
        val count: Int? = null,
        val source: String = "",
        val at: Long = 0,
        val mu: Int? = null,
        val muAt: Long = 0,
        val muDone: Boolean = false,
    )

    const val SOURCE_COVERAGE = "coverage"
    const val SOURCE_MANGADEX = "mangadex"
    const val SOURCE_MANGAUPDATES = "mangaupdates"

    val ASK_AGAIN = 30.days.inWholeMilliseconds
    val REFRESH = 14.days.inWholeMilliseconds

    fun merge(old: Known?, count: Int?, source: String, now: Long): Known {
        val base = old ?: Known()
        if (count == null || count <= 0) return if (base.count != null) base else base.copy(source = source, at = now)
        return if ((base.count ?: 0) >= count) base else base.copy(count = count, source = source, at = now)
    }

    fun withMangaUpdates(old: Known?, volumes: Int?, completed: Boolean, coverage: Int?, now: Long): Known {
        val base = (old ?: Known()).copy(muAt = now, muDone = completed)
        val n = volumes?.takeIf { it > 0 } ?: return base
        val cov = maxOf(coverage ?: 0, if (base.source == SOURCE_COVERAGE) base.count ?: 0 else 0)
        return if (cov > n) {
            base.copy(count = cov, source = SOURCE_COVERAGE, at = now, mu = n)
        } else {
            base.copy(count = n, source = SOURCE_MANGAUPDATES, at = now, mu = n)
        }
    }

    fun withoutCoverage(known: Map<Long, Known>): Map<Long, Known> = known.mapValues { (_, k) ->
        when {
            k.source != SOURCE_COVERAGE -> k
            k.mu != null -> k.copy(count = k.mu, source = SOURCE_MANGAUPDATES)
            else -> k.copy(count = null, source = "", at = 0)
        }
    }

    fun askMangaUpdates(k: Known?, releasing: Boolean, now: Long): Boolean = when {
        k == null || k.muAt == 0L -> true
        k.muDone -> false
        k.mu != null -> releasing && now - k.muAt >= REFRESH
        else -> now - k.muAt >= ASK_AGAIN
    }

    fun shouldAsk(k: Known?, now: Long): Boolean = k == null || (k.count == null && now - k.at >= ASK_AGAIN)

    fun countsOf(known: Map<Long, Known>): Map<Long, Int> =
        known.mapNotNull { (id, k) -> k.count?.let { id to it } }.toMap()
}
