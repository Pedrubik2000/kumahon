package eu.kanade.tachiyomi.data.releases

import chimahon.anilist.AniListLibraryEntry
import chimahon.releases.VolState
import chimahon.releases.VolumeRow
import chimahon.releases.WatchStatus
import chimahon.releases.WatchedSeries
import eu.kanade.tachiyomi.data.coverage.Coverage
import eu.kanade.tachiyomi.data.coverage.CoverageMatch
import java.time.LocalDate
import java.time.temporal.ChronoUnit

object WatchList {
    const val WINDOW_DAYS = 7L

    fun statusOf(listStatus: String): WatchStatus? = when (listStatus) {
        "CURRENT", "REPEATING" -> WatchStatus.READING

        else -> null
    }

    fun build(entries: List<AniListLibraryEntry>, localMax: Map<Long, Int>, stored: List<WatchedSeries>): List<WatchedSeries> =
        buildWithSkips(entries, localMax, stored).first

    data class Skipped(val mediaId: Long, val reason: String, val title: String)

    fun buildWithSkips(entries: List<AniListLibraryEntry>, localMax: Map<Long, Int>, stored: List<WatchedSeries>): Pair<List<WatchedSeries>, List<Skipped>> {
        val old = stored.associateBy { it.anilistId }
        val skipped = mutableListOf<Skipped>()
        val list = entries.mapNotNull { e ->
            val status = statusOf(e.status) ?: return@mapNotNull null
            fun skip(reason: String): WatchedSeries? {
                skipped += Skipped(e.mediaId, reason, e.native ?: e.romaji ?: e.english ?: "?")
                return null
            }
            if (e.format == AniListLibraryEntry.NOVEL) return@mapNotNull skip("NOVEL")
            if (e.format == "ONE_SHOT") return@mapNotNull skip("ONE_SHOT")
            val last = lastKnownVol(localMax[e.mediaId], e.progressVolumes)

            val prev = old[e.mediaId]
            val title = prev?.jpTitle?.takeIf { it.isNotBlank() } ?: e.native?.takeIf { it.isNotBlank() } ?: return@mapNotNull skip("NO_NATIVE_TITLE")
            WatchedSeries(e.mediaId, title, prev?.publisher, last, status, prev?.autoFetch, prev?.watching)
        }.distinctBy { it.anilistId }
        return list to skipped
    }

    fun lastKnownVol(localMax: Int?, progressVolumes: Int): Int = maxOf(localMax ?: 0, progressVolumes, 0)

    fun behind(lastKnownVol: Int, newest: Int): Int = if (lastKnownVol <= 0) 0 else maxOf(0, newest - lastKnownVol - 1)

    private fun waiting(s: WatchedSeries, rows: List<VolumeRow>) = rows.filter { it.anilistId == s.anilistId && it.vol > s.lastKnownVol }

    fun dailyListings(series: List<WatchedSeries>, rows: List<VolumeRow>, today: LocalDate): Set<Long> =
        series.filter { s ->
            val w = waiting(s, rows).filter { it.state < VolState.ON_TABLET }
            val dates = w.mapNotNull { it.date }
            dates.isEmpty() || dates.any { ChronoUnit.DAYS.between(today, it) in -WINDOW_DAYS..WINDOW_DAYS }
        }.mapTo(linkedSetOf()) { it.anilistId }

    fun dailyCoverage(series: List<WatchedSeries>, rows: List<VolumeRow>, today: LocalDate, local: Map<Long, Set<Int>>? = null): Set<Long> =
        series.filter { s ->
            if (s.status != WatchStatus.READING) return@filter false
            val w = waiting(s, rows)

            if (w.any { it.state == VolState.ON_TABLET && (local == null || it.vol in local[s.anilistId].orEmpty()) }) return@filter false
            val open = w.filter { it.state < VolState.ON_TABLET }
            open.isEmpty() || open.any { it.date.let { d -> d == null || d <= today } }
        }.mapTo(linkedSetOf()) { it.anilistId }

    fun forceCoverage(s: WatchedSeries, rows: List<VolumeRow>, today: LocalDate): Boolean =
        waiting(s, rows).any { it.state < VolState.ON_TABLET && it.date.let { d -> d != null && d <= today && ChronoUnit.DAYS.between(d, today) <= WINDOW_DAYS } }

    fun bestSources(coverages: Collection<Coverage>, order: List<Long>): Map<Int, String> {
        val inOrder = CoverageMatch.ordered(coverages, order)
        val names = inOrder.associate { it.sourceId to it.sourceName }
        return CoverageMatch.firstSource(inOrder).mapValues { names.getValue(it.value) }
    }
}
