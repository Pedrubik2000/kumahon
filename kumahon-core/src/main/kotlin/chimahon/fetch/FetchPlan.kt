package chimahon.fetch

import eu.kanade.tachiyomi.data.coverage.Coverage
import eu.kanade.tachiyomi.data.coverage.CoverageMatch

class Fb(val source: Long, val url: String, val volumes: Set<Int>)

class FetchSpec(val source: Long, val link: String, val volumes: List<Int>, val fallbacks: List<Fb>)

object FetchPlan {
    fun forVolume(volume: Int, order: List<Coverage>): FetchSpec? {
        val links = CoverageMatch.links(volume, order)
        val (source, link) = links.firstOrNull() ?: return null
        fun held(s: Long, url: String) = order.first { it.sourceId == s }.volumes.filterValues { it == url }.keys
        return FetchSpec(source, link, held(source, link).sorted(), links.drop(1).map { (s, u) -> Fb(s, u, held(s, u)) })
    }

    fun single(volume: Int, order: List<Coverage>): FetchSpec? {
        fun held(s: Long, url: String) = order.first { it.sourceId == s }.volumes.filterValues { it == url }.keys
        val links = CoverageMatch.links(volume, order).filter { (s, u) -> held(s, u) == setOf(volume) }
        val (source, link) = links.firstOrNull() ?: return null
        return FetchSpec(source, link, listOf(volume), links.drop(1).map { (s, u) -> Fb(s, u, setOf(volume)) })
    }

    fun plan(wanted: Collection<Int>, order: List<Coverage>): List<FetchSpec> {
        val covered = mutableSetOf<Int>()
        val specs = mutableListOf<FetchSpec>()
        wanted.sorted().forEach { v ->
            if (v in covered) return@forEach
            val spec = forVolume(v, order) ?: return@forEach
            covered += spec.volumes
            specs += spec
        }
        return specs
    }
}
