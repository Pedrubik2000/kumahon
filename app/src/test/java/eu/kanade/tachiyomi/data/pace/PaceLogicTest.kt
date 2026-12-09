package eu.kanade.tachiyomi.data.pace

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class PaceLogicTest {

    private val zone = ZoneId.of("Europe/Madrid")

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0) = ZonedDateTime.of(y, m, d, h, min, 0, 0, zone)

    private val monday = Cadence(Speed.WEEKLY, 1)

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
        PaceLogic.short(at(2026, 12, 14, 4)) shouldBe "Mon 4:00"
    }

    @Test
    fun `a paused series opens up to the mark page and blocks what follows`() {
        val s = PaceState(on = true, cadence = monday, lockUntil = 1000, markChapter = 7, markVolume = 6, markPage = 112)
        PaceLogic.blocked(s, 500, 7, 6, 112) shouldBe false
        PaceLogic.blocked(s, 500, 7, 6, 113) shouldBe true
        PaceLogic.blocked(s, 500, 8, 7, 1) shouldBe true
        PaceLogic.blocked(s, 500, 5, 5, 200) shouldBe false
        PaceLogic.blocked(s, 1000, 7, 6, 113) shouldBe false
        PaceLogic.blocked(s.copy(on = false), 500, 7, 6, 113) shouldBe false
    }

    @Test
    fun `a copy of the marked volume is judged by its number, an unnumbered one is blocked`() {
        val s = PaceState(on = true, cadence = monday, lockUntil = 1000, markChapter = 7, markVolume = 6, markPage = 112)
        PaceLogic.blocked(s, 500, 99, 6, 112) shouldBe false
        PaceLogic.blocked(s, 500, 99, 6, 113) shouldBe true
        PaceLogic.blocked(s, 500, 99, null, 1) shouldBe true
        PaceLogic.blocked(s.copy(markVolume = 0), 500, 99, 3, 1) shouldBe true
        PaceLogic.blocked(s.copy(markVolume = 0), 500, 7, null, 112) shouldBe false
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
}
