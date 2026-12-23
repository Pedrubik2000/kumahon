package chimahon.anilist

import kotlinx.serialization.Serializable
import java.text.Normalizer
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

@Serializable
data class Cadence(val speed: Speed, val day: Int, val anchor: Long = 0, val day2: Int = 0, val intervalDays: Int = 0) {
    val suggested get() = intervalDays > 0
    val duration get() = if (intervalDays == 1) "1 day" else "$intervalDays days"
    val ready: Boolean get() = speed != Speed.BIWEEKLY || anchor != 0L

    val twice: Boolean get() = speed == Speed.MONTHLY && day2 in 1..31 && day2 != day

    val label: String get() = when {
        intervalDays == 7 -> "Suggested · Weekly"
        intervalDays == 1 -> "Suggested · Daily"
        suggested -> "Suggested · Every $duration"
        twice -> TWICE_LABEL
        else -> speed.label
    }

    val days: List<Int> get() = if (twice) listOf(safeDay, day2).sorted() else listOf(safeDay)

    val safeDay: Int get() = day.coerceIn(1, if (speed == Speed.MONTHLY) 31 else 7)

    val weekday: String get() = DayOfWeek.of(day.coerceIn(1, 7)).getDisplayName(TextStyle.FULL, Locale.ENGLISH)

    val phrase: String
        get() = when (speed) {
            Speed.WEEKLY -> "every $weekday"
            Speed.BIWEEKLY -> "every other $weekday"
            Speed.MONTHLY -> if (twice) "twice a month, on the ${ordinal(days[0])} and ${ordinal(days[1])}" else "every month on the ${ordinal(safeDay)}"
        }

    companion object {
        const val TWICE_LABEL = "Twice a month"

        fun ordinal(d: Int) = "$d" + (if (d in 11..13) "th" else when (d % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" })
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
    val markOrder: Int = -1,
    val markManga: Long = 0,
    val plusOneAt: Long = 0,
    val prevProgress: Int = 0,
    val chapterDone: Int = 0,
    val pending: Int? = null,
    val pendingForce: Boolean = false,
    val notes: List<PaceNote> = emptyList(),
    val complete: Boolean = false,
    val guessDay: Int = 0,
    @kotlinx.serialization.Transient val pauses: List<ReadingPause> = emptyList(),
    @kotlinx.serialization.Transient val suggestedDays: Int = 7,
) {
    val offered get() = cadence ?: Cadence(Speed.WEEKLY, 1, intervalDays = suggestedDays)
    val heading get() = if (offered.suggested) "Reading pace" else "Magazine pace"
    val description get() = if (offered.suggested) offered.label else listOfNotNull(offered.label, magazine).joinToString(" · ")
    val readerDescription get() = if (offered.suggested) "$heading · $description" else
        listOfNotNull(heading, magazine, "new chapter ${offered.phrase}").joinToString(" · ")
    val expiry get() = maxOf(lockUntil, pauses.maxOfOrNull { it.until } ?: 0L)
    val needsSetup get() = !on && cadence?.ready != true
    val saveLabel get() = if (needsSetup) "Save and turn on" else "Save"
    fun locked(now: Long) = (on && lockUntil > now) || pauses.any { it.until > now }
    fun undoable(now: Long) = pauses.filter { it.until > now && it.undoable(now) }
    fun readerUndo(now: Long) = undoable(now).maxByOrNull { it.created }
    fun volumePauseCadence(now: Long, pending: Boolean) = cadence?.takeIf { on && it.ready && !pending && !locked(now) }

    fun previouslyDue(now: Long) = on && lockUntil in 1..now && notes.isNotEmpty()
}

data class ChapterRelease(val number: Int, val date: LocalDate)

object PaceLogic {

    fun estimate(releases: List<ChapterRelease>, today: LocalDate): Int? {
        val six = releases.filter { it.number > 0 && it.date <= today }
            .groupBy { it.number }.toSortedMap().values.toList().takeLast(6)
            .map { editions -> editions.minBy { it.date } }
        if (six.size < 6 || six.last().date < today.minusDays(90)) return null
        if (six.zipWithNext().any { (a, b) ->
                b.number != a.number + 1 || b.date < a.date || b.date > a.date.plusDays(90)
            }) return null
        val span = six.last().date.toEpochDay() - six.first().date.toEpochDay()
        return if (span == 0L) null else ((span + 2) / 5).toInt().coerceAtLeast(1)
    }

    const val UNDO_MS = 10 * 60_000L

    const val STEP_MS = 2_000L

    fun holdDelay(repeats: Int): Long = if (repeats == 0) 400 else if (repeats < 8) 150 else 50

    fun day(now: ZonedDateTime, at: ZonedDateTime): String =
        at.format(DateTimeFormatter.ofPattern(if (at.isBefore(now.plusDays(7))) "EEE" else "d MMM", Locale.ENGLISH))

    fun unlockAt(now: ZonedDateTime, c: Cadence): ZonedDateTime {
        if (c.suggested) return now.plusDays(c.intervalDays.toLong())
        val day = c.safeDay
        val weekday = c.day.coerceIn(1, 7)
        val base = LocalDate.ofEpochDay(c.anchor).with(TemporalAdjusters.nextOrSame(DayOfWeek.of(weekday)))
        var d = now.toLocalDate()
        while (true) {
            val release = when (c.speed) {
                Speed.WEEKLY -> d.dayOfWeek.value == weekday
                Speed.BIWEEKLY -> d.dayOfWeek.value == weekday && Math.floorMod(d.toEpochDay() - base.toEpochDay(), 14L) == 0L
                Speed.MONTHLY -> c.days.any { d.dayOfMonth == min(it, d.lengthOfMonth()) }
            }
            val at = d.atTime(4, 0).atZone(now.zone)
            if (release && at.isAfter(now)) return at
            d = d.plusDays(1)
        }
    }

    fun fromDates(dates: List<LocalDate>): Cadence? {
        val recent = dates.distinct().sortedDescending().take(16)
        if (recent.size < 4) return null
        val gaps = recent.zipWithNext { a, b -> java.time.temporal.ChronoUnit.DAYS.between(b, a) }.filter { it > 0 }.sorted()
        val gap = gaps.getOrNull(gaps.size / 2) ?: return null
        val weekday = recent.groupingBy { it.dayOfWeek.value }.eachCount().maxBy { it.value }.key
        val last = recent.first().with(TemporalAdjusters.previousOrSame(DayOfWeek.of(weekday)))
        return when (gap) {
            in 5..9 -> Cadence(Speed.WEEKLY, weekday)
            in 10..20 -> Cadence(Speed.BIWEEKLY, weekday, last.toEpochDay())
            in 21..45 -> Cadence(Speed.MONTHLY, recent.map { it.dayOfMonth }.sorted()[recent.size / 2])
            else -> null
        }
    }

    fun guessDay(dates: List<LocalDate>): Int? =
        dates.distinct().takeIf { it.isNotEmpty() }?.groupingBy { it.dayOfWeek.value }?.eachCount()?.maxBy { it.value }?.key

    fun firstReadingDate(now: ZonedDateTime = ZonedDateTime.now()): LocalDate =
        now.toLocalDate().plusDays(if (now.hour < 4) 0 else 1)

    fun anchorFor(today: LocalDate, day: Int): Long =
        today.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(day.coerceIn(1, 7)))).toEpochDay()

    fun startsSecond(old: Cadence?, day: Int, today: LocalDate): Boolean =
        old != null && old.speed == Speed.BIWEEKLY && old.anchor != 0L && old.day == day &&
            Math.floorMod(anchorFor(today, day) - anchorFor(LocalDate.ofEpochDay(old.anchor), day), 14L) != 0L

    fun cadenceFor(old: Cadence?, speed: Speed, day: Int, second: Boolean, today: LocalDate, day2: Int = 0): Cadence {
        val anchor = if (speed == Speed.BIWEEKLY) anchorFor(today, day) + (if (second) 7 else 0) else old?.anchor ?: 0
        return Cadence(speed, day, anchor, if (speed == Speed.MONTHLY && day2 != day) day2.coerceIn(0, 31) else 0)
    }

    fun until(at: ZonedDateTime): String = at.format(DateTimeFormatter.ofPattern("EEE d MMM, H:mm", Locale.ENGLISH))

    fun short(at: ZonedDateTime): String = at.format(DateTimeFormatter.ofPattern("'Locked until' d MMM", Locale.ENGLISH))

    fun blocked(s: PaceState, now: Long, chapterId: Long, volume: Int?, order: Int, mangaId: Long, page: Int): Boolean {
        if (!s.on || s.lockUntil <= now) return false
        val known = volume != null && s.markVolume > 0
        if (chapterId == s.markChapter || (known && volume == s.markVolume)) return page > s.markPage
        if (order >= 0 && s.markOrder >= 0 && mangaId == s.markManga) return order > s.markOrder
        return !known || volume!! > s.markVolume
    }

    fun nextTick(states: Collection<PaceState>, now: Long): Long? =
        states.flatMap { s ->
            listOfNotNull(
                s.lockUntil.takeIf { s.on && it > now },
                s.pauses.map { it.until }.filter { it > now }.minOrNull(),
                s.pauses.map { it.created + UNDO_MS + 1 }.filter { it > now }.minOrNull(),
                s.plusOneAt.takeIf { s.on && it > 0 && now < it + UNDO_MS }?.let { it + ((now - it) / 60_000 + 1) * 60_000 },
            )
        }.minOrNull()

    fun recent(notes: List<PaceNote>, n: Int = 5): List<Pair<Int, String>> =
        notes.sortedByDescending { it.chapter }.take(n).map { it.chapter to it.text.ifBlank { "no note" } }

    fun withNote(notes: List<PaceNote>, note: PaceNote): List<PaceNote> = notes.filterNot { it.chapter == note.chapter } + note

    fun undoMinutes(plusOneAt: Long, now: Long): Int? =
        (UNDO_MS - (now - plusOneAt)).takeIf { it > 0 && plusOneAt > 0 }?.let { ((it + 59_999) / 60_000).toInt() }

    fun <T> cut(items: List<T>, blocked: (T) -> Boolean, sentinel: T): List<T>? {
        val at = items.indexOfFirst(blocked)
        return if (at < 0) null else items.subList(0, at) + sentinel
    }

    fun lookAgain(s: PaceState, seenThisRun: Boolean): Boolean = !seenThisRun && !(s.looked && s.cadence != null)

    fun unset(mediaStatus: String?, other: String): String = when (mediaStatus) {
        "FINISHED" -> "Finished"
        "HIATUS" -> "On hiatus"
        "CANCELLED" -> "Cancelled"
        else -> other
    } + " · Set it"

    fun base(cached: Int, pending: Int?, live: Int?): Int = maxOf(cached, pending ?: 0, live ?: 0)
}

object Magazines {

    private class Row(val key: String, val name: String, val cadence: Cadence, val exact: Boolean = false, val fallback: Boolean = false)

    private val table = listOf(
        Row("weekly shonen jump", "Weekly Shōnen Jump", Cadence(Speed.WEEKLY, 1)),
        Row("weekly shonen magazine", "Weekly Shōnen Magazine", Cadence(Speed.WEEKLY, 3)),
        Row("weekly shonen sunday", "Weekly Shōnen Sunday", Cadence(Speed.WEEKLY, 3)),
        Row("weekly shonen champion", "Weekly Shōnen Champion", Cadence(Speed.WEEKLY, 4)),
        Row("weekly young jump", "Weekly Young Jump", Cadence(Speed.WEEKLY, 4)),
        Row("weekly young magazine", "Weekly Young Magazine", Cadence(Speed.WEEKLY, 1)),
        Row("weekly morning", "Weekly Morning", Cadence(Speed.WEEKLY, 4)),
        Row("morning", "Morning", Cadence(Speed.WEEKLY, 4), exact = true),
        Row("big comic spirits", "Big Comic Spirits", Cadence(Speed.WEEKLY, 1)),
        Row("big comic original", "Big Comic Original", Cadence(Speed.BIWEEKLY, 5)),
        Row("big comic superior", "Big Comic Superior", Cadence(Speed.BIWEEKLY, 5)),
        Row("big comic", "Big Comic", Cadence(Speed.BIWEEKLY, 5), exact = true),
        Row("young animal", "Young Animal", Cadence(Speed.BIWEEKLY, 5)),
        Row("young king ours", "Young King Ours", Cadence(Speed.MONTHLY, 30)),
        Row("young king", "Young King", Cadence(Speed.BIWEEKLY, 2)),
        Row("shonen gangan", "Monthly Shōnen Gangan", Cadence(Speed.MONTHLY, 12)),
        Row("good! afternoon", "good! Afternoon", Cadence(Speed.MONTHLY, 7)),
        Row("monthly afternoon", "Monthly Afternoon", Cadence(Speed.MONTHLY, 25)),
        Row("comic zenon", "Comic Zenon", Cadence(Speed.MONTHLY, 25)),
        Row("comic flapper", "Comic Flapper", Cadence(Speed.MONTHLY, 5)),
        Row("ultra jump", "Ultra Jump", Cadence(Speed.MONTHLY, 19)),
        Row("jump sq", "Jump SQ.", Cadence(Speed.MONTHLY, 4)),
        Row("harta", "Harta", Cadence(Speed.MONTHLY, 15), exact = true),
        Row("kiss", "Kiss", Cadence(Speed.MONTHLY, 25), exact = true),
        Row("manga time kirara max", "Manga Time Kirara Max", Cadence(Speed.MONTHLY, 19)),
        Row("manga time kirara forward", "Manga Time Kirara Forward", Cadence(Speed.MONTHLY, 24)),
        Row("manga time kirara carat", "Manga Time Kirara Carat", Cadence(Speed.MONTHLY, 28)),
        Row("manga time kirara miracle", "Manga Time Kirara Miracle!", Cadence(Speed.MONTHLY, 16)),
        Row("manga time kirara", "Manga Time Kirara", Cadence(Speed.MONTHLY, 9), exact = true),
        Row("monthly shonen magazine", "Monthly Shōnen Magazine", Cadence(Speed.MONTHLY, 6)),
        Row("monthly shonen sunday", "Monthly Shōnen Sunday", Cadence(Speed.MONTHLY, 12)),
        Row("afternoon", "Monthly Afternoon", Cadence(Speed.MONTHLY, 25), exact = true),
        Row("monthly young magazine", "Monthly Young Magazine", Cadence(Speed.MONTHLY, 20)),
        Row("shonen ace", "Monthly Shōnen Ace", Cadence(Speed.MONTHLY, 26)),
        Row("comic alive", "Monthly Comic Alive", Cadence(Speed.MONTHLY, 27)),
        Row("comic zero-sum", "Monthly Comic Zero-Sum", Cadence(Speed.MONTHLY, 28)),
        Row("dengeki daioh", "Dengeki Daioh", Cadence(Speed.MONTHLY, 27)),
        Row("gangan joker", "Gangan Joker", Cadence(Speed.MONTHLY, 22)),
        Row("young magazine", "Weekly Young Magazine", Cadence(Speed.WEEKLY, 1), exact = true, fallback = true),
        Row("dengeki maoh", "Dengeki Maoh", Cadence(Speed.MONTHLY, 27)),
        Row("comic yuri hime", "Comic Yuri Hime", Cadence(Speed.MONTHLY, 18)),
        Row("bessatsu shonen magazine", "Bessatsu Shōnen Magazine", Cadence(Speed.MONTHLY, 9)),
        Row("shonen sirius", "Monthly Shōnen Sirius", Cadence(Speed.MONTHLY, 26)),
        Row("dessert", "Dessert", Cadence(Speed.MONTHLY, 24), exact = true),
        Row("bessatsu margaret", "Bessatsu Margaret", Cadence(Speed.MONTHLY, 13)),
        Row("hana to yume", "Hana to Yume", Cadence(Speed.MONTHLY, 5, day2 = 20), exact = true),
        Row("comic hu", "Comic Hu", Cadence(Speed.MONTHLY, 4, day2 = 19), exact = true),
    )

    private val folded by lazy { table.map { Row(key(it.key), it.name, it.cadence, it.exact, it.fallback) } }

    private val period = Regex("""\((weekly|monthly|bi-?weekly)\)""")
    private val bracket = Regex("""\([^)]*\)""")
    private val weekly = Regex("""\b(shuukan|shukan|syukan)\b""")
    private val monthly = Regex("""\b(gekkan|getsukan)\b""")
    private val spaces = Regex("""\s+""")

    fun key(name: String): String {
        var k = Normalizer.normalize(name.lowercase(Locale.ENGLISH), Normalizer.Form.NFD)
            .filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }
        period.find(k)?.let { k = it.groupValues[1] + " " + k.replace(it.value, " ") }
        k = k.replace(bracket, " ").replace("shounen", "shonen").replace(weekly, "weekly").replace(monthly, "monthly").replace("ou", "o").replace("uu", "u")
        return k.replace(spaces, " ").trim()
    }

    fun find(names: List<String>): Pair<String, Cadence>? =
        (find(names, false) ?: find(names, true))?.let { it.name to it.cadence }

    private fun find(names: List<String>, fallback: Boolean): Row? =
        names.firstNotNullOfOrNull { n -> key(n).let { k -> folded.firstOrNull { it.fallback == fallback && if (it.exact) it.key == k else it.key in k } } }

    fun lookup(names: List<String>): Cadence? = find(names)?.second

    fun name(names: List<String>): String? = find(names)?.first ?: names.firstOrNull()
}
