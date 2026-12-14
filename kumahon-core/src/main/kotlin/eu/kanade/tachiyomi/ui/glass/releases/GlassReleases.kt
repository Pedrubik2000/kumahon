package eu.kanade.tachiyomi.ui.glass.releases

import chimahon.releases.ReleaseEngine
import chimahon.releases.ReleaseState
import chimahon.releases.VolState
import chimahon.releases.VolumeRow
import chimahon.releases.WatchStatus
import chimahon.releases.WatchedSeries
import eu.kanade.tachiyomi.data.releases.WatchList
import java.time.LocalDate

enum class ReleasesFilter {
    ALL, UP_TO_DATE;

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: ALL
    }
}

data class ReleaseItem(val series: WatchedSeries, val row: VolumeRow, val dimmed: Boolean, val behind: Int = 0, val upToDate: Boolean = false)

data class DaySection(val date: LocalDate, val items: List<ReleaseItem>)

data class Timeline(
    val past: List<DaySection>,
    val upcoming: List<DaySection>,
    val noDate: List<ReleaseItem>,
    val outToday: Int,
    val nextUp: ReleaseItem?,

    val unwatched: Int = 0,
) {
    val isEmpty: Boolean get() = past.isEmpty() && upcoming.isEmpty() && noDate.isEmpty()
}

object GlassReleases {
    const val PAST_DAYS = 28L

    const val FIRST_BADGE_DAYS = 7L

    private fun newestRows(state: ReleaseState): List<VolumeRow> =
        state.rows.groupBy { it.anilistId }.values.map { rows -> rows.maxBy { it.vol } }

    fun visible(r: VolumeRow, today: LocalDate): Boolean {
        val d = r.date ?: return r.state == VolState.ON_SOURCES
        return d > today || today.toEpochDay() - d.toEpochDay() <= ReleaseEngine.NEWS_DAYS
    }

    fun build(state: ReleaseState, today: LocalDate, filter: ReleasesFilter = ReleasesFilter.ALL, showUnwatched: Boolean = false): Timeline {
        val byId = state.series.associateBy { it.anilistId }
        val all = newestRows(state).mapNotNull { r ->
            val s = byId[r.anilistId]?.takeIf { it.status == WatchStatus.READING } ?: return@mapNotNull null
            if (r.state == VolState.READ || !visible(r, today)) return@mapNotNull null
            val behind = WatchList.behind(s.lastKnownVol, r.vol)
            val upToDate = s.lastKnownVol > 0 && behind == 0

            if (filter == ReleasesFilter.UP_TO_DATE && !upToDate) return@mapNotNull null
            ReleaseItem(s, r, dimmed = s.watching == false, behind = behind, upToDate = upToDate)
        }
        val items = if (showUnwatched) all else all.filter { it.series.watching != false }

        val order = compareBy<ReleaseItem>({ it.row.date }, { it.series.jpTitle }, { it.row.vol })
        val dated = items.filter { it.row.date != null }.sortedWith(order)
        val past = dated.filter {
            val d = it.row.date!!
            d <= today && (it.row.state < VolState.ON_TABLET || !d.isBefore(today.minusDays(PAST_DAYS)))
        }
        val upcoming = dated.filter { it.row.date!! > today }
        return Timeline(
            past = sections(past),
            upcoming = sections(upcoming),
            noDate = items.filter { it.row.date == null }.sortedWith(compareBy({ it.series.jpTitle }, { it.row.vol })),
            outToday = past.count { it.row.date == today },
            nextUp = upcoming.firstOrNull(),
            unwatched = all.filter { it.series.watching == false }.distinctBy { it.series.anilistId }.size,
        )
    }

    private fun sections(sorted: List<ReleaseItem>) =
        sorted.groupBy { it.row.date!! }.map { (d, l) -> DaySection(d, l) }

    fun newCount(state: ReleaseState, today: LocalDate, seen: LocalDate?): Int {
        val since = seen ?: today.minusDays(FIRST_BADGE_DAYS)
        val reading = state.series.filter { it.status == WatchStatus.READING && it.watching != false }.mapTo(hashSetOf()) { it.anilistId }
        return newestRows(state).count {
            it.anilistId in reading && it.state >= VolState.RELEASED && it.state < VolState.READ &&
                it.date != null && it.date!! > since && it.date!! <= today && visible(it, today)
        }
    }

    fun daysTo(today: LocalDate, date: LocalDate): Int = (date.toEpochDay() - today.toEpochDay()).toInt()
}
