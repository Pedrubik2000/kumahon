package kumahon.desktop

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class StatsRange(val label: String, val days: Long?) {
    WEEK("7 days", 7), MONTH("30 days", 30), QUARTER("90 days", 90), YEAR("Year", 365), ALL("All", null)
}

data class TitleStat(val series: String, val ms: Long, val chars: Int, val sessions: Int, val last: Long)

data class StatsSummary(
    val ms: Long,
    val chars: Int,
    val sessions: Int,
    val charsPerHour: Long?,
    val streak: Int,
    val longest: Int,
    val days: List<Pair<LocalDate, Long>>,
    val titles: List<TitleStat>,
    val list: List<ReadingSession>,
)

fun sessionDay(s: ReadingSession, zone: ZoneId): LocalDate = Instant.ofEpochMilli(s.start).atZone(zone).toLocalDate()

fun streaks(readDays: Set<LocalDate>, today: LocalDate): Pair<Int, Int> {
    var current = 0
    var d = if (today in readDays) today else today.minusDays(1)
    while (d in readDays) { current++; d = d.minusDays(1) }
    var longest = 0
    var run = 0
    var prev: LocalDate? = null
    for (day in readDays.sorted()) {
        run = if (prev != null && day == prev.plusDays(1)) run + 1 else 1
        longest = maxOf(longest, run)
        prev = day
    }
    return current to longest
}

fun summarize(all: List<ReadingSession>, range: StatsRange, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): StatsSummary {
    val from = range.days?.let { today.minusDays(it - 1) }
    val inRange = all.filter { s -> from == null || !sessionDay(s, zone).isBefore(from) }
    val ms = inRange.sumOf { it.ms }
    val chars = inRange.sumOf { it.chars }
    val (streak, longest) = streaks(all.filter { it.ms > 0 }.map { sessionDay(it, zone) }.toSet(), today)
    val byDay = all.groupBy { sessionDay(it, zone) }.mapValues { (_, v) -> v.sumOf { it.ms } }
    val days = (13 downTo 0).map { today.minusDays(it.toLong()) }.map { it to (byDay[it] ?: 0L) }
    val titles = inRange.groupBy { it.series }.map { (series, v) -> TitleStat(series, v.sumOf { it.ms }, v.sumOf { it.chars }, v.size, v.maxOf { it.end }) }
        .sortedByDescending { it.ms }
    return StatsSummary(
        ms, chars, inRange.size,
        if (ms >= 60_000 && chars > 0) chars * 3_600_000L / ms else null,
        streak, longest, days, titles, inRange.sortedByDescending { it.start },
    )
}

fun duration(ms: Long): String {
    val m = ms / 60_000
    return if (m < 60) "${m}m" else "${m / 60}h ${m % 60}m"
}

fun count(n: Long): String = "%,d".format(n)
