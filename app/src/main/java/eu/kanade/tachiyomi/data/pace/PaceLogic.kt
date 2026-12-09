package eu.kanade.tachiyomi.data.pace

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.min

enum class Speed(val label: String) {
    WEEKLY("Weekly"),
    BIWEEKLY("Every 2 weeks"),
    MONTHLY("Monthly"),
}

/** [day] = ISO weekday 1..7 (weekly, biweekly) or day of the month 1..31 (monthly); [anchor] = epoch day of a release day (biweekly). */
@Serializable
data class Cadence(val speed: Speed, val day: Int, val anchor: Long = 0) {
    val weekday: String get() = DayOfWeek.of(day.coerceIn(1, 7)).getDisplayName(TextStyle.FULL, Locale.ENGLISH)

    val phrase: String
        get() = when (speed) {
            Speed.WEEKLY -> "every $weekday"
            Speed.BIWEEKLY -> "every other $weekday"
            Speed.MONTHLY -> "every month on the $day" + (if (day in 11..13) "th" else when (day % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" })
        }
}

@Serializable
data class PaceNote(val chapter: Int, val volume: Int, val text: String, val at: Long)

@Serializable
data class PaceState(
    val on: Boolean = false,
    val cadence: Cadence? = null,
    val magazine: String? = null,
    val looked: Boolean = false,
    val lockUntil: Long = 0,
    val markChapter: Long = 0,
    val markVolume: Int = 0,
    val markPage: Int = 0,
    val plusOneAt: Long = 0,
    val prevProgress: Int = 0,
    val pending: Int? = null,
    val notes: List<PaceNote> = emptyList(),
    val complete: Boolean = false,
) {
    fun locked(now: Long) = on && lockUntil > now

    fun previouslyDue(now: Long) = on && lockUntil in 1..now
}

object PaceLogic {

    const val UNDO_MS = 10 * 60_000L

    /** 4:00 local on the first release day whose 4:00 is after [now]: a moment before 4:00 still belongs to the day before. */
    fun unlockAt(now: ZonedDateTime, c: Cadence): ZonedDateTime {
        val base = LocalDate.ofEpochDay(c.anchor).with(TemporalAdjusters.nextOrSame(DayOfWeek.of(c.day.coerceIn(1, 7))))
        var d = now.toLocalDate()
        while (true) {
            val release = when (c.speed) {
                Speed.WEEKLY -> d.dayOfWeek.value == c.day
                Speed.BIWEEKLY -> d.dayOfWeek.value == c.day && Math.floorMod(d.toEpochDay() - base.toEpochDay(), 14L) == 0L
                Speed.MONTHLY -> d.dayOfMonth == min(c.day, d.lengthOfMonth())
            }
            val at = d.atTime(4, 0).atZone(now.zone)
            if (release && at.isAfter(now)) return at
            d = d.plusDays(1)
        }
    }

    /** The first release day on or after [today]: where a biweekly series starts counting. */
    fun anchorFor(today: LocalDate, day: Int): Long =
        today.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(day.coerceIn(1, 7)))).toEpochDay()

    fun until(at: ZonedDateTime): String = at.format(DateTimeFormatter.ofPattern("EEE d MMM, H:mm", Locale.ENGLISH))

    fun short(at: ZonedDateTime): String = at.format(DateTimeFormatter.ofPattern("EEE H:mm", Locale.ENGLISH))

    /** Past the mark: a later volume, or a later page of the marked one. A volume with no number is only judged by its id. */
    fun blocked(s: PaceState, now: Long, chapterId: Long, volume: Int?, page: Int): Boolean {
        if (!s.locked(now)) return false
        if (chapterId == s.markChapter) return page > s.markPage
        return volume != null && s.markVolume > 0 && volume > s.markVolume
    }

    /** The last [n] notes of the series, newest chapter first, as "Ch 47 · text" / "Ch 46 · no note". */
    fun recent(notes: List<PaceNote>, n: Int = 5): List<Pair<Int, String>> =
        notes.sortedByDescending { it.chapter }.take(n).map { it.chapter to it.text.ifBlank { "no note" } }

    /** [chapter]'s note put in, replacing the one it already has. */
    fun withNote(notes: List<PaceNote>, note: PaceNote): List<PaceNote> = notes.filterNot { it.chapter == note.chapter } + note

    fun undoMinutes(plusOneAt: Long, now: Long): Int? =
        (UNDO_MS - (now - plusOneAt)).takeIf { it > 0 && plusOneAt > 0 }?.let { ((it + 59_999) / 60_000).toInt() }
}

/** The magazine a series runs in → its speed and usual release day. Names as MangaUpdates writes them. */
object Magazines {

    private val table = listOf(
        "weekly shonen jump" to Cadence(Speed.WEEKLY, 1),
        "weekly shonen magazine" to Cadence(Speed.WEEKLY, 3),
        "weekly shonen sunday" to Cadence(Speed.WEEKLY, 3),
        "weekly shonen champion" to Cadence(Speed.WEEKLY, 4),
        "weekly young jump" to Cadence(Speed.WEEKLY, 4),
        "weekly young magazine" to Cadence(Speed.WEEKLY, 1),
        "weekly morning" to Cadence(Speed.WEEKLY, 4),
        "big comic spirits" to Cadence(Speed.WEEKLY, 1),
        "young animal" to Cadence(Speed.BIWEEKLY, 5),
        "monthly shonen magazine" to Cadence(Speed.MONTHLY, 6),
        "monthly shonen sunday" to Cadence(Speed.MONTHLY, 12),
        "monthly afternoon" to Cadence(Speed.MONTHLY, 25),
        "monthly young magazine" to Cadence(Speed.MONTHLY, 20),
        "monthly shonen ace" to Cadence(Speed.MONTHLY, 26),
        "monthly comic alive" to Cadence(Speed.MONTHLY, 27),
        "monthly comic zero-sum" to Cadence(Speed.MONTHLY, 28),
        "dengeki daioh" to Cadence(Speed.MONTHLY, 27),
        "gangan joker" to Cadence(Speed.MONTHLY, 22),
    )

    private fun key(name: String) = name.lowercase().replace("ō", "o").replace("ū", "u").replace("shounen", "shonen")

    /** The cadence of the first of [names] (a series can have several magazines) the table knows; null = not found. */
    fun lookup(names: List<String>): Cadence? =
        names.firstNotNullOfOrNull { n -> key(n).let { k -> table.firstOrNull { it.first in k }?.second } }

    fun name(names: List<String>): String? = names.firstOrNull { lookup(listOf(it)) != null } ?: names.firstOrNull()
}
