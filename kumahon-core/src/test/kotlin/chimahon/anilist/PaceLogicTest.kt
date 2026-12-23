package chimahon.anilist

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class PaceLogicTest {

    @Test fun `six recent chapters give five gaps and duplicates do not move the original date`() {
        val today = LocalDate.of(2026, 12, 22)
        fun releases(vararg ages: Int) = ages.mapIndexed { i, age -> ChapterRelease(20 + i, today.minusDays(age.toLong())) }
        val recent = releases(120, 52, 40, 30, 30, 12, 0)
        PaceLogic.estimate(recent.reversed() + ChapterRelease(21, today), today) shouldBe 10
        PaceLogic.estimate(releases(53, 35, 26, 14, 7, 0), today) shouldBe 11
        PaceLogic.estimate(releases(5, 4, 3, 2, 1, 0), today) shouldBe 1
        listOf(
            emptyList(), recent.takeLast(5), releases(0, 0, 0, 0, 0, 0), releases(50, 40, 30, 10, 12, 0),
            releases(125, 118, 111, 104, 97, 91), releases(160, 40, 30, 20, 10, 0),
            releases(40, 30, 20, 10, 0, -1), recent.filter { it.number != 23 },
        ).forEach { PaceLogic.estimate(it, today) shouldBe null }
    }

    @Test fun `suggestions start at pause time even across daylight saving`() {
        val state = PaceState(suggestedDays = 10)
        state.description shouldBe "Suggested · Every 10 days"
        PaceLogic.unlockAt(at(2026, 3, 24, 15, 35), state.offered) shouldBe at(2026, 4, 3, 15, 35)
        PaceState().description shouldBe "Suggested · Weekly"
        PaceLogic.cadenceFor(state.offered, Speed.WEEKLY, 3, false, LocalDate.now()) shouldBe Cadence(Speed.WEEKLY, 3)
    }

    private val zone = ZoneId.of("Europe/Madrid")

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0) = ZonedDateTime.of(y, m, d, h, min, 0, 0, zone)

    private val monday = Cadence(Speed.WEEKLY, 1)

    @Test
    fun `repeat taps cannot start a second volume check or pause`() {
        val ready = PaceState(on = true, cadence = monday)
        ready.volumePauseCadence(5, pending = false) shouldBe monday
        repeat(12) { ready.volumePauseCadence(5, pending = true) shouldBe null }
        val first = ReadingPause("a", 5, 100, Boundary(1, 172))
        val second = first.copy(id = "b", created = 6)
        val paused = ready.copy(pauses = listOf(second, first))
        paused.volumePauseCadence(7, pending = false) shouldBe null
        paused.readerUndo(7) shouldBe second
        paused.copy(pauses = listOf(first)).readerUndo(7) shouldBe first
        paused.volumePauseCadence(101, pending = false) shouldBe monday
    }

    @Test
    fun `sunday night waits for monday 4 the next day`() {
        PaceLogic.unlockAt(at(2026, 12, 6, 23), monday) shouldBe at(2026, 12, 7, 4)
    }

    @Test
    fun `monday before 4 opens the same monday`() {
        PaceLogic.unlockAt(at(2026, 12, 7, 3), monday) shouldBe at(2026, 12, 7, 4)
    }

    @Test
    fun `monday after 4 waits for the next monday`() {
        PaceLogic.unlockAt(at(2026, 12, 7, 5), monday) shouldBe at(2026, 12, 14, 4)
        PaceLogic.unlockAt(at(2026, 12, 7, 4), monday) shouldBe at(2026, 12, 14, 4)
    }

    @Test
    fun `monthly on the 25th`() {
        val c = Cadence(Speed.MONTHLY, 25)
        PaceLogic.unlockAt(at(2026, 12, 8, 10), c) shouldBe at(2026, 12, 25, 4)
        PaceLogic.unlockAt(at(2026, 12, 25, 5), c) shouldBe at(2027, 1, 25, 4)
    }

    @Test
    fun `monthly at the end of a short month`() {
        val c = Cadence(Speed.MONTHLY, 31)
        PaceLogic.unlockAt(at(2027, 1, 31, 10), c) shouldBe at(2027, 2, 28, 4)
        PaceLogic.unlockAt(at(2027, 2, 28, 3), c) shouldBe at(2027, 2, 28, 4)
    }

    @Test
    fun `every two weeks counts from its anchor`() {
        val c = Cadence(Speed.BIWEEKLY, 1, anchor = LocalDate.of(2026, 12, 7).toEpochDay())
        PaceLogic.unlockAt(at(2026, 12, 8, 10), c) shouldBe at(2026, 12, 21, 4)
        PaceLogic.unlockAt(at(2026, 12, 21, 10), c) shouldBe at(2027, 1, 4, 4)
    }

    @Test
    fun `anchor is the first release day on or after today`() {
        LocalDate.ofEpochDay(PaceLogic.anchorFor(LocalDate.of(2026, 12, 8), 1)) shouldBe LocalDate.of(2026, 12, 14)
        LocalDate.ofEpochDay(PaceLogic.anchorFor(LocalDate.of(2026, 12, 7), 1)) shouldBe LocalDate.of(2026, 12, 7)
    }

    @Test
    fun `dates read like the bands`() {
        PaceLogic.until(at(2026, 12, 14, 4)) shouldBe "Mon 14 Dec, 4:00"
        PaceLogic.short(at(2026, 12, 14, 4)) shouldBe "Locked until 14 Dec"
    }

    @Test
    fun `a paused series opens up to the mark page and blocks what follows`() {
        val s = PaceState(on = true, cadence = monday, lockUntil = 1000, markChapter = 7, markVolume = 6, markPage = 112)
        PaceLogic.blocked(s, 500, 7, 6, -1, 0, 112) shouldBe false
        PaceLogic.blocked(s, 500, 7, 6, -1, 0, 113) shouldBe true
        PaceLogic.blocked(s, 500, 8, 7, -1, 0, 1) shouldBe true
        PaceLogic.blocked(s, 500, 5, 5, -1, 0, 200) shouldBe false
        PaceLogic.blocked(s, 1000, 7, 6, -1, 0, 113) shouldBe false
        PaceLogic.blocked(s.copy(on = false), 500, 7, 6, -1, 0, 113) shouldBe false
    }

    @Test
    fun `a copy of the marked volume is judged by its number, an unnumbered one is blocked`() {
        val s = PaceState(on = true, cadence = monday, lockUntil = 1000, markChapter = 7, markVolume = 6, markPage = 112)
        PaceLogic.blocked(s, 500, 99, 6, -1, 0, 112) shouldBe false
        PaceLogic.blocked(s, 500, 99, 6, -1, 0, 113) shouldBe true
        PaceLogic.blocked(s, 500, 99, null, -1, 0, 1) shouldBe true
        PaceLogic.blocked(s.copy(markVolume = 0), 500, 99, 3, -1, 0, 1) shouldBe true
        PaceLogic.blocked(s.copy(markVolume = 0), 500, 7, null, -1, 0, 112) shouldBe false
    }

    @Test
    fun `order decides earlier and later when a volume has no number`() {
        val s = PaceState(on = true, cadence = monday, lockUntil = 1000, markChapter = 7, markVolume = 0, markOrder = 4, markManga = 0, markPage = 112)
        PaceLogic.blocked(s, 500, 3, null, 3, 0, 1) shouldBe false
        PaceLogic.blocked(s, 500, 7, null, 4, 0, 112) shouldBe false
        PaceLogic.blocked(s, 500, 7, null, 4, 0, 113) shouldBe true
        PaceLogic.blocked(s, 500, 8, null, 5, 0, 1) shouldBe true
        PaceLogic.blocked(s, 500, 9, 9, 6, 0, 1) shouldBe true
    }

    @Test
    fun `another copy never compares by the order of the marked copy`() {
        val s = PaceState(on = true, cadence = monday, lockUntil = 1000, markChapter = 7, markVolume = 6, markOrder = 4, markManga = 10, markPage = 112)
        PaceLogic.blocked(s, 500, 9, 5, 99, 11, 1) shouldBe false
        PaceLogic.blocked(s, 500, 9, 7, 0, 11, 1) shouldBe true
        PaceLogic.blocked(s, 500, 9, null, 0, 11, 1) shouldBe true
        PaceLogic.blocked(s, 500, 9, null, 3, 10, 1) shouldBe false
        PaceLogic.blocked(s, 500, 9, null, 5, 10, 1) shouldBe true
    }

    @Test
    fun `a title is looked up again while its speed is unknown, once per run`() {
        val unknown = PaceState(looked = true)
        PaceLogic.lookAgain(unknown, false) shouldBe true
        PaceLogic.lookAgain(unknown, true) shouldBe false
        PaceLogic.lookAgain(PaceState(), false) shouldBe true
        PaceLogic.lookAgain(PaceState(looked = true, cadence = monday), false) shouldBe false
    }

    @Test
    fun `names are cleaned before they are matched`() {
        Magazines.lookup(listOf("Morning (Kodansha)")) shouldBe Cadence(Speed.WEEKLY, 4)
        Magazines.lookup(listOf("  MORNING ")) shouldBe Cadence(Speed.WEEKLY, 4)
        Magazines.lookup(listOf("Shōnen Gangan (Square Enix)")) shouldBe Cadence(Speed.MONTHLY, 12)
        Magazines.lookup(listOf("Shounen Gangan")) shouldBe Cadence(Speed.MONTHLY, 12)
        Magazines.lookup(listOf("Shuukan Young Jump (Shueisha)")) shouldBe Cadence(Speed.WEEKLY, 4)
        Magazines.lookup(listOf("Kiss (Kodansha)")) shouldBe Cadence(Speed.MONTHLY, 25)
        Magazines.lookup(listOf("Morning Two (Kodansha)")) shouldBe null
    }

    @Test
    fun `the cut keeps what is open and ends on the very same stop item every time`() {
        val stop = "stop"
        PaceLogic.cut(listOf("a", "b", "c", "d"), { it >= "c" }, stop) shouldBe listOf("a", "b", stop)
        PaceLogic.cut(listOf("a", "b"), { it >= "c" }, stop) shouldBe null
        PaceLogic.cut(listOf("c", "d"), { it >= "c" }, stop) shouldBe listOf(stop)
        (PaceLogic.cut(listOf("a", "c"), { it >= "c" }, stop)!!.last() === PaceLogic.cut(listOf("a", "b", "c"), { it >= "c" }, stop)!!.last()) shouldBe true
    }

    @Test
    fun `the clock ticks at the next unlock or the next undo minute`() {
        val locked = PaceState(on = true, cadence = monday, lockUntil = 900_000, plusOneAt = 100_000)
        PaceLogic.nextTick(listOf(locked), 100_000) shouldBe 160_000L
        PaceLogic.nextTick(listOf(locked), 100_000 + PaceLogic.UNDO_MS) shouldBe 900_000L
        PaceLogic.nextTick(listOf(locked), 900_000) shouldBe null
        PaceLogic.nextTick(listOf(locked.copy(on = false)), 0) shouldBe null
    }

    @Test
    fun `an every two weeks speed is not ready until its date is picked`() {
        Cadence(Speed.BIWEEKLY, 5).ready shouldBe false
        Cadence(Speed.BIWEEKLY, 5, anchor = 20000).ready shouldBe true
        Cadence(Speed.WEEKLY, 5).ready shouldBe true
    }

    @Test
    fun `an out of range day never loops`() {
        PaceLogic.unlockAt(at(2026, 12, 8, 10), Cadence(Speed.WEEKLY, 9)) shouldBe at(2026, 12, 13, 4)
        PaceLogic.unlockAt(at(2026, 12, 8, 10), Cadence(Speed.WEEKLY, -3)) shouldBe at(2026, 12, 14, 4)
        PaceLogic.unlockAt(at(2026, 12, 8, 10), Cadence(Speed.MONTHLY, 0)) shouldBe at(2027, 1, 1, 4)
        PaceLogic.unlockAt(at(2026, 12, 8, 10), Cadence(Speed.MONTHLY, 99)) shouldBe at(2026, 12, 31, 4)
        PaceLogic.unlockAt(at(2026, 12, 8, 10), Cadence(Speed.BIWEEKLY, 12, anchor = 0)) shouldBe PaceLogic.unlockAt(at(2026, 12, 8, 10), Cadence(Speed.BIWEEKLY, 7, anchor = 0))
    }

    @Test
    fun `a chosen biweekly anchor decides which monday`() {
        val a = Cadence(Speed.BIWEEKLY, 1, anchor = LocalDate.of(2026, 12, 14).toEpochDay())
        val b = Cadence(Speed.BIWEEKLY, 1, anchor = LocalDate.of(2026, 12, 21).toEpochDay())
        PaceLogic.unlockAt(at(2026, 12, 8, 10), a) shouldBe at(2026, 12, 14, 4)
        PaceLogic.unlockAt(at(2026, 12, 8, 10), b) shouldBe at(2026, 12, 21, 4)
        PaceLogic.unlockAt(at(2026, 12, 14, 5), a) shouldBe at(2026, 12, 28, 4)
    }

    @Test
    fun `the chapter a plus one builds on is the highest of cached, unsent and live`() {
        PaceLogic.base(47, null, null) shouldBe 47
        PaceLogic.base(47, 48, null) shouldBe 48
        PaceLogic.base(47, null, 50) shouldBe 50
        PaceLogic.base(47, 48, 49) shouldBe 49
    }

    @Test
    fun `previously needs notes and a passed lock`() {
        val s = PaceState(on = true, cadence = monday, lockUntil = 1000, notes = listOf(PaceNote(47, 6, "", 0)))
        s.previouslyDue(999) shouldBe false
        s.previouslyDue(1000) shouldBe true
        s.copy(notes = emptyList()).previouslyDue(1000) shouldBe false
        s.copy(on = false).previouslyDue(1000) shouldBe false
        s.copy(lockUntil = 0).previouslyDue(1000) shouldBe false
    }

    @Test
    fun `previously shows the last five notes newest first`() {
        val notes = (40..47).map { PaceNote(it, 6, if (it == 46) "" else "n$it", 0) }
        PaceLogic.recent(notes) shouldBe listOf(47 to "n47", 46 to "no note", 45 to "n45", 44 to "n44", 43 to "n43")
        PaceLogic.withNote(notes, PaceNote(47, 6, "new", 0)).first { it.chapter == 47 }.text shouldBe "new"
    }

    @Test
    fun `undo shows the minutes left for ten minutes`() {
        PaceLogic.undoMinutes(0, 1) shouldBe null
        PaceLogic.undoMinutes(1_000, 1_000 + 60_000) shouldBe 9
        PaceLogic.undoMinutes(1_000, 1_000 + PaceLogic.UNDO_MS) shouldBe null
    }

    @Test
    fun `known magazines give a speed and a day in MangaUpdates spelling`() {
        Magazines.lookup(listOf("Shuukan Shounen Jump")) shouldBe Cadence(Speed.WEEKLY, 1)
        Magazines.lookup(listOf("Shuukan Shounen Magazine")) shouldBe Cadence(Speed.WEEKLY, 3)
        Magazines.lookup(listOf("Shuukan Shounen Sunday")) shouldBe Cadence(Speed.WEEKLY, 3)
        Magazines.lookup(listOf("Shuukan Young Jump")) shouldBe Cadence(Speed.WEEKLY, 4)
        Magazines.lookup(listOf("Shuukan Young Magazine")) shouldBe Cadence(Speed.WEEKLY, 1)
        Magazines.lookup(listOf("Big Comic Spirits")) shouldBe Cadence(Speed.WEEKLY, 1)
        Magazines.lookup(listOf("Gekkan Shounen Sunday")) shouldBe Cadence(Speed.MONTHLY, 12)
        Magazines.lookup(listOf("Afternoon")) shouldBe Cadence(Speed.MONTHLY, 25)
        Magazines.lookup(listOf("Young Animal")) shouldBe Cadence(Speed.BIWEEKLY, 5)
    }

    @Test
    fun `more MangaUpdates magazines`() {
        Magazines.lookup(listOf("Morning")) shouldBe Cadence(Speed.WEEKLY, 4)
        Magazines.lookup(listOf("Morning Two")) shouldBe null
        Magazines.lookup(listOf("Big Comic Original")) shouldBe Cadence(Speed.BIWEEKLY, 5)
        Magazines.lookup(listOf("Big Comic Superior")) shouldBe Cadence(Speed.BIWEEKLY, 5)
        Magazines.lookup(listOf("Shounen Gangan")) shouldBe Cadence(Speed.MONTHLY, 12)
        Magazines.lookup(listOf("Gangan Powered", "Gangan Online", "Shounen Gangan")) shouldBe Cadence(Speed.MONTHLY, 12)
        Magazines.lookup(listOf("Good! Afternoon")) shouldBe Cadence(Speed.MONTHLY, 7)
        Magazines.lookup(listOf("Afternoon")) shouldBe Cadence(Speed.MONTHLY, 25)
        Magazines.lookup(listOf("Gekkan Young Magazine")) shouldBe Cadence(Speed.MONTHLY, 20)
        Magazines.lookup(listOf("Young Magazine", "Gekkan Young Magazine", "Bessatsu Young Magazine")) shouldBe Cadence(Speed.MONTHLY, 20)
        Magazines.lookup(listOf("Comic Dengeki Daioh")) shouldBe Cadence(Speed.MONTHLY, 27)
        Magazines.lookup(listOf("Manga Time Kirara Max")) shouldBe Cadence(Speed.MONTHLY, 19)
        Magazines.lookup(listOf("Kiss")) shouldBe Cadence(Speed.MONTHLY, 25)
        Magazines.lookup(listOf("Harta")) shouldBe Cadence(Speed.MONTHLY, 15)
        Magazines.lookup(listOf("Kiss x Sis")) shouldBe null
        Magazines.lookup(listOf("Young King Ours")) shouldBe Cadence(Speed.MONTHLY, 30)
        Magazines.lookup(listOf("Jump SQ.")) shouldBe Cadence(Speed.MONTHLY, 4)
        Magazines.lookup(listOf("Shounen Jump +", "Manga Hack", "Kurage Bunch")) shouldBe null
    }

    @Test
    fun `other spellings of the same magazines match too`() {
        Magazines.lookup(listOf("Weekly Shounen Jump")) shouldBe Cadence(Speed.WEEKLY, 1)
        Magazines.lookup(listOf("Weekly Shōnen Magazine")) shouldBe Cadence(Speed.WEEKLY, 3)
        Magazines.lookup(listOf("WEEKLY SHONEN SUNDAY")) shouldBe Cadence(Speed.WEEKLY, 3)
        Magazines.lookup(listOf("Shounen Jump (Weekly)")) shouldBe Cadence(Speed.WEEKLY, 1)
        Magazines.lookup(listOf("Shonen Jump (Weekly) (Shueisha)")) shouldBe Cadence(Speed.WEEKLY, 1)
        Magazines.lookup(listOf("Young Jump (Weekly)")) shouldBe Cadence(Speed.WEEKLY, 4)
        Magazines.lookup(listOf("Shounen Magazine (Monthly)")) shouldBe Cadence(Speed.MONTHLY, 6)
        Magazines.lookup(listOf("Some Web Site", "Shuukan Shounen Sunday")) shouldBe Cadence(Speed.WEEKLY, 3)
        Magazines.lookup(listOf("Shounen Jump +")) shouldBe null
        Magazines.lookup(listOf("Pixiv Comic")) shouldBe null
        Magazines.lookup(emptyList()) shouldBe null
    }

    @Test
    fun `magazine names show in the brief's spelling`() {
        Magazines.name(listOf("Shuukan Shounen Magazine")) shouldBe "Weekly Shōnen Magazine"
        Magazines.name(listOf("Pixiv Comic", "Shuukan Shounen Jump")) shouldBe "Weekly Shōnen Jump"
        Magazines.name(listOf("Pixiv Comic")) shouldBe "Pixiv Comic"
    }

    @Test
    fun `the paused page says when a chapter comes`() {
        monday.phrase shouldBe "every Monday"
        Cadence(Speed.MONTHLY, 22).phrase shouldBe "every month on the 22nd"
    }
    @Test
    fun `the speed comes from chapter release dates when the magazine is unknown`() {
        val slave = listOf("2026-10-03", "2026-09-21", "2026-09-04", "2026-08-22", "2026-07-24", "2026-07-10", "2026-06-27", "2026-06-13", "2026-05-29", "2026-05-01").map(LocalDate::parse)
        val c = PaceLogic.fromDates(slave)!!
        c.speed shouldBe Speed.BIWEEKLY
        c.ready shouldBe true
        PaceLogic.fromDates(listOf("2026-12-01", "2026-11-24", "2026-11-17", "2026-11-10").map(LocalDate::parse))!!.let {
            it.speed shouldBe Speed.WEEKLY
            it.day shouldBe 2
        }
        PaceLogic.fromDates(listOf("2026-12-25", "2026-11-25", "2026-10-25", "2026-09-25").map(LocalDate::parse))!!.let {
            it.speed shouldBe Speed.MONTHLY
            it.day shouldBe 25
        }
        PaceLogic.fromDates(slave.take(3)) shouldBe null
    }

    @Test
    fun `holding a stepper button waits, then counts, then counts faster`() {
        (0..9).map { PaceLogic.holdDelay(it) } shouldBe listOf(400L, 150L, 150L, 150L, 150L, 150L, 150L, 150L, 50L, 50L)
    }

    @Test
    fun `the stop button names the weekday of a near release and the date of a far one`() {
        PaceLogic.day(at(2026, 12, 18, 15), at(2026, 12, 25, 4)) shouldBe "Fri"
        PaceLogic.day(at(2026, 12, 18, 15), at(2026, 12, 21, 4)) shouldBe "Mon"
        PaceLogic.day(at(2026, 12, 18, 15), at(2027, 1, 19, 4)) shouldBe "19 Jan"
    }

    @Test
    fun `twice a month opens on both days`() {
        val c = Cadence(Speed.MONTHLY, 4, day2 = 19)
        c.twice shouldBe true
        c.label shouldBe "Twice a month"
        c.phrase shouldBe "twice a month, on the 4th and 19th"
        PaceLogic.unlockAt(at(2026, 12, 5, 10), c) shouldBe at(2026, 12, 19, 4)
        PaceLogic.unlockAt(at(2026, 12, 19, 5), c) shouldBe at(2027, 1, 4, 4)
        PaceLogic.unlockAt(at(2027, 1, 2, 5), c) shouldBe at(2027, 1, 4, 4)
        Cadence(Speed.MONTHLY, 15, day2 = 31).let { PaceLogic.unlockAt(at(2027, 2, 16, 5), it) shouldBe at(2027, 2, 28, 4) }
    }

    @Test
    fun `plain cadences are not twice a month`() {
        Cadence(Speed.MONTHLY, 25).twice shouldBe false
        Cadence(Speed.MONTHLY, 25, day2 = 25).twice shouldBe false
        Cadence(Speed.WEEKLY, 1, day2 = 3).twice shouldBe false
        Cadence(Speed.MONTHLY, 25).label shouldBe "Monthly"
        Cadence(Speed.MONTHLY, 1).phrase shouldBe "every month on the 1st"
        val today = LocalDate.of(2026, 12, 20)
        PaceLogic.cadenceFor(null, Speed.MONTHLY, 4, false, today, 19) shouldBe Cadence(Speed.MONTHLY, 4, 0, 19)
        PaceLogic.cadenceFor(null, Speed.MONTHLY, 4, false, today, 4).twice shouldBe false
        PaceLogic.cadenceFor(Cadence(Speed.MONTHLY, 4, 0, 19), Speed.WEEKLY, 2, false, today, 19).day2 shouldBe 0
    }

    @Test
    fun `every 2 weeks starts on the saved next date and keeps the other one when picked`() {
        val today = LocalDate.of(2026, 12, 20)
        val saved = Cadence(Speed.BIWEEKLY, 5, LocalDate.of(2026, 12, 18).toEpochDay())
        val now = at(2026, 12, 20, 12)
        PaceLogic.startsSecond(saved, 5, today) shouldBe true
        PaceLogic.unlockAt(now, saved) shouldBe at(2027, 1, 1, 4)
        PaceLogic.unlockAt(now, PaceLogic.cadenceFor(saved, Speed.BIWEEKLY, 5, true, today)) shouldBe at(2027, 1, 1, 4)
        val moved = PaceLogic.cadenceFor(saved, Speed.BIWEEKLY, 5, false, today)
        PaceLogic.unlockAt(now, moved) shouldBe at(2026, 12, 25, 4)
        PaceLogic.startsSecond(moved, 5, today) shouldBe false
        for (n in 0L..40L) {
            val d = today.plusDays(n)
            val again = PaceLogic.cadenceFor(saved, Speed.BIWEEKLY, 5, PaceLogic.startsSecond(saved, 5, d), d)
            val noon = d.atTime(12, 0).atZone(zone)
            PaceLogic.unlockAt(noon, again) shouldBe PaceLogic.unlockAt(noon, saved)
        }
        PaceLogic.startsSecond(saved, 3, today) shouldBe false
        PaceLogic.startsSecond(null, 5, today) shouldBe false
        PaceLogic.startsSecond(Cadence(Speed.BIWEEKLY, 5), 5, today) shouldBe false
    }

    @kotlinx.serialization.Serializable
    private enum class OldSpeed { WEEKLY, BIWEEKLY, MONTHLY }

    @kotlinx.serialization.Serializable
    private data class OldCadence(val speed: OldSpeed, val day: Int, val anchor: Long = 0)

    @kotlinx.serialization.Serializable
    private data class OldState(val on: Boolean = false, val cadence: OldCadence? = null, val magazine: String? = null)

    @Test
    fun `an older version reads a twice a month state as monthly on the first day`() {
        val writer = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val text = writer.encodeToString(PaceState.serializer(), PaceState(cadence = Cadence(Speed.MONTHLY, 4, day2 = 19), magazine = "Comic Hu", guessDay = 3))
        writer.decodeFromString(OldState.serializer(), text) shouldBe OldState(cadence = OldCadence(OldSpeed.MONTHLY, 4), magazine = "Comic Hu")
        writer.decodeFromString(PaceState.serializer(), """{"cadence":{"speed":"MONTHLY","day":25}}""").cadence shouldBe Cadence(Speed.MONTHLY, 25)
    }

    @Test
    fun `magazine names as MangaUpdates writes them`() {
        Magazines.lookup(listOf("Comic Hu")) shouldBe Cadence(Speed.MONTHLY, 4, day2 = 19)
        Magazines.lookup(listOf("Hana to Yume")) shouldBe Cadence(Speed.MONTHLY, 5, day2 = 20)
        Magazines.lookup(listOf("Young Magazine")) shouldBe Cadence(Speed.WEEKLY, 1)
        Magazines.name(listOf("Young Magazine")) shouldBe "Weekly Young Magazine"
        Magazines.lookup(listOf("Young Magazine Web")) shouldBe null
        Magazines.lookup(listOf("Monthly Young Magazine")) shouldBe Cadence(Speed.MONTHLY, 20)
        Magazines.lookup(listOf("Weekly Young Magazine")) shouldBe Cadence(Speed.WEEKLY, 1)
        Magazines.lookup(listOf("Comic Yuri Hime")) shouldBe Cadence(Speed.MONTHLY, 18)
        Magazines.lookup(listOf("Comic Yuri hime")) shouldBe Cadence(Speed.MONTHLY, 18)
        Magazines.lookup(listOf("Dengeki Maoh")) shouldBe Cadence(Speed.MONTHLY, 27)
        Magazines.lookup(listOf("Dengeki Daioh")) shouldBe Cadence(Speed.MONTHLY, 27)
        Magazines.lookup(listOf("Bessatsu Shounen Magazine")) shouldBe Cadence(Speed.MONTHLY, 9)
        Magazines.lookup(listOf("Shounen Sirius")) shouldBe Cadence(Speed.MONTHLY, 26)
        Magazines.lookup(listOf("Dessert")) shouldBe Cadence(Speed.MONTHLY, 24)
        Magazines.lookup(listOf("Bessatsu Margaret")) shouldBe Cadence(Speed.MONTHLY, 13)
        listOf("Ura Sunday", "Manga One", "Comiplex", "Magazine Pocket", "Sunday Web Every", "Tonari no Young Jump", "Young Ace", "Manga Action", "Wings", "YOU", "Comic Blade", "Comic Ride")
            .filter { Magazines.lookup(listOf(it)) != null } shouldBe emptyList()
    }

    @Test
    fun `the weekday guess is the most common release weekday`() {
        PaceLogic.guessDay(emptyList()) shouldBe null
        PaceLogic.guessDay(listOf(LocalDate.of(2026, 12, 18), LocalDate.of(2026, 12, 11), LocalDate.of(2026, 12, 7))) shouldBe 5
    }
}
