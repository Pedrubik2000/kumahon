package chimahon.anilist

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

class PaceEngineTest {

    @Test fun `suggestion is opt in and a later estimate cannot move a saved pause`(@org.junit.jupiter.api.io.TempDir dir: java.io.File) {
        val file = dir.resolve("reading.json")
        val store = ReadingStore(file)
        val e = engine(store)
        e.update(9) { it.copy(suggestedDays = 10) }
        store.title(9).cadence shouldBe null
        e.of(9).on shouldBe false
        e.toggle(9, true)
        val c = checkNotNull(store.title(9).cadence)
        c.intervalDays shouldBe 10
        val zone = java.time.ZoneOffset.UTC
        val now = java.time.ZonedDateTime.now(zone)
        val pause = store.pause(9, Boundary(1, 17), c, zone, now.toInstant().toEpochMilli())
        pause.until shouldBe now.plusDays(10).toInstant().toEpochMilli()
        val reopened = engine(ReadingStore(file))
        reopened.update(9) { it.copy(suggestedDays = 5) }
        reopened.of(9).on shouldBe true
        reopened.of(9).offered shouldBe c
        reopened.of(9).expiry shouldBe pause.until
    }

    private val saved = HashMap<Long, String>()
    private val sent = ArrayList<Pair<Long, Int>>()
    private var live: Int? = 4
    private var online = true

    private fun engine(reading: ReadingStore? = null) = PaceEngine(
        CoroutineScope(Dispatchers.Unconfined),
        object : PaceStorage {
            override fun readAll() = saved.toMap()
            override fun write(key: Long, raw: String) { saved[key] = raw }
            override fun backup(key: Long, raw: String, error: Throwable) { saved.remove(key) }
        },
        object : PaceRemote {
            override fun cached(mediaId: Long) = 2
            override suspend fun live(mediaId: Long) = live
            override suspend fun set(mediaId: Long, chapter: Int) = online.also { if (it) sent += mediaId to chapter }
        },
        reading,
    ).also { runBlocking { it.loaded.await() } }

    @Test
    fun `Young Animal setup enables a chosen Friday across restart and pause`(@org.junit.jupiter.api.io.TempDir dir: java.io.File) {
        val file = dir.resolve("reading.json")
        val e = engine(ReadingStore(file))
        e.update(7) { it.copy(cadence = Magazines.lookup(listOf("Young Animal")), complete = true) }
        val initial = e.of(7)
        initial.cadence shouldBe Cadence(Speed.BIWEEKLY, 5)
        initial.needsSetup shouldBe true
        val zone = java.time.ZoneId.of("Asia/Tokyo")
        val now = java.time.ZonedDateTime.of(2026, 12, 25, 4, 0, 0, 0, zone)
        PaceLogic.firstReadingDate(now.minusMinutes(1)) shouldBe now.toLocalDate()
        val start = PaceLogic.firstReadingDate(now)
        val chosen = PaceLogic.cadenceFor(initial.cadence, Speed.BIWEEKLY, 5, true, start)
        e.setCadence(7, chosen, initial.needsSetup)
        e.completeIf(7, true)
        val store = ReadingStore(file)
        val reopened = engine(store)
        reopened.of(7).on shouldBe true
        val savedPace = reopened.of(7).volumePauseCadence(now.toInstant().toEpochMilli(), false)
        savedPace shouldBe chosen
        val pause = store.pause(7, Boundary(1, 17), checkNotNull(savedPace), zone, now.toInstant().toEpochMilli())
        pause.until shouldBe now.plusWeeks(2).toInstant().toEpochMilli()
        sent.isEmpty() shouldBe true
    }

    @Test
    fun `unknown schedule allows manual setup and later edits respect explicit off`(@org.junit.jupiter.api.io.TempDir dir: java.io.File) {
        val e = engine(ReadingStore(dir.resolve("read.json")))
        e.of(1).needsSetup shouldBe true
        e.setCadence(1, Cadence(Speed.WEEKLY, 2), e.of(1).needsSetup)
        e.of(1).on shouldBe true
        e.toggle(1, false)
        e.of(1).needsSetup shouldBe false
        e.setCadence(1, Cadence(Speed.MONTHLY, 8), e.of(1).needsSetup)
        e.of(1).on shouldBe false
        e.toggle(1, true)
        e.of(1).on shouldBe true
        e.update(1) { it.copy(lockUntil = Long.MAX_VALUE) }
        e.setCadence(1, Cadence(Speed.WEEKLY, 5))
        e.of(1).cadence shouldBe Cadence(Speed.MONTHLY, 8)
    }

    @Test
    fun `plus one counts from the highest of cached and live and sends it`() {
        val e = engine()
        val said = ArrayList<String?>()
        e.press(9, 9, 9, 1, 1, 0, 3) { said += it } shouldBe true
        sent shouldBe listOf(9L to 5)
        said shouldBe listOf("Chapter 5 marked")
        e.of(9).pending shouldBe null
    }

    @Test
    fun `offline keeps the chapter pending and flush sends it later`() {
        val e = engine()
        online = false
        e.press(9, 9, 9, 1, 1, 0, 3) { }
        e.of(9).pending shouldBe 5
        online = true
        runBlocking { e.flush(9, 9) }
        sent shouldBe listOf(9L to 5)
        e.of(9).pending shouldBe null
    }

    @Test
    fun `a locked series refuses plus one and undo goes back`() {
        val e = engine()
        e.update(9) { it.copy(on = true, lockUntil = System.currentTimeMillis() + 60_000) }
        e.press(9, 9, 9, 1, 1, 0, 3) { } shouldBe false
        e.undo(9, 9)
        sent shouldBe listOf(9L to 0)
        e.of(9).lockUntil shouldBe 0
    }

    @Test
    fun `state survives a restart`() {
        engine().setChapter(9, 9, 7) { }
        engine().of(9).pending shouldBe null
        saved.containsKey(9) shouldBe true
    }

    private fun waitFor(what: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!what() && System.currentTimeMillis() < end) Thread.sleep(10)
    }

    private val weekly = Cadence(Speed.WEEKLY, 5)

    @Test
    fun `steps change the number at once and are sent once after the last one`() {
        val e = engine()
        repeat(5) { e.step(9, 9, 1, waitMs = 200) { } }
        e.of(9).pending shouldBe 7
        sent shouldBe emptyList()
        waitFor { sent.isNotEmpty() }
        Thread.sleep(400)
        sent shouldBe listOf(9L to 7)
        e.of(9).pending shouldBe null
    }

    @Test
    fun `minus stops at zero and a step that changes nothing sends nothing`() {
        val e = engine()
        repeat(4) { e.step(9, 9, -1, waitMs = 50) { } }
        e.of(9).pending shouldBe 0
        waitFor { sent.isNotEmpty() }
        sent shouldBe listOf(9L to 0)
        e.update(9) { it.copy(pending = 0) }
        e.step(9, 9, -1, waitMs = 50) { }
        Thread.sleep(200)
        sent shouldBe listOf(9L to 0)
    }

    @Test
    fun `a step that cannot be sent stays pending and says so`() {
        val e = engine()
        online = false
        val said = ArrayList<String?>()
        e.step(9, 9, 1, waitMs = 50) { said += it }
        waitFor { said.isNotEmpty() }
        said shouldBe listOf("Saved here, AniList later")
        e.of(9).pending shouldBe 3
        online = true
        runBlocking { e.flush(9, 9) }
        sent shouldBe listOf(9L to 3)
    }

    @Test
    fun `stop locks at the reading place and changes no number`() {
        val e = engine()
        e.update(9) { it.copy(on = true, cadence = weekly) }
        e.stop(9, 9, 9, 31, 4, 2, 17) shouldBe true
        val s = e.of(9)
        s.locked(System.currentTimeMillis()) shouldBe true
        listOf(s.markChapter, s.markVolume.toLong(), s.markOrder.toLong(), s.markPage.toLong(), s.markManga) shouldBe listOf(31L, 4L, 2L, 17L, 9L)
        s.pending shouldBe null
        s.chapterDone shouldBe 2
        s.notes.map { it.chapter to it.text } shouldBe listOf(2 to "")
        sent shouldBe emptyList()
        e.stop(9, 9, 9, 31, 4, 2, 18) shouldBe false
    }

    @Test
    fun `stop needs the pace on`() {
        val e = engine()
        e.stop(9, 9, 9, 31, 4, 2, 17) shouldBe false
        e.update(9) { it.copy(cadence = weekly) }
        e.stop(9, 9, 9, 31, 4, 2, 17) shouldBe false
        e.of(9).lockUntil shouldBe 0
    }

    @Test
    fun `undo of a stop unlocks and keeps the number and a written note`() {
        val e = engine()
        e.update(9) { it.copy(on = true, cadence = weekly) }
        e.stop(9, 9, 9, 31, 4, 2, 17)
        e.unstop(9)
        e.of(9).lockUntil shouldBe 0
        e.of(9).plusOneAt shouldBe 0
        e.of(9).notes shouldBe emptyList()
        e.stop(9, 9, 9, 31, 4, 2, 17)
        e.saveNote(9, 2, 4, " the duel ")
        e.step(9, 9, 1, waitMs = 50) { }
        e.unstop(9)
        e.of(9).notes.map { it.chapter to it.text } shouldBe listOf(2 to "the duel")
        waitFor { sent.isNotEmpty() }
        sent shouldBe listOf(9L to 3)
    }

    @Test
    fun `a note is saved for the chapter shown and replaces the one it had`() {
        val e = engine()
        e.saveNote(9, 39, 3, "first")
        e.saveNote(9, 40, 3, "other")
        e.saveNote(9, 39, 3, "second")
        e.of(9).notes.map { it.chapter to it.text }.sortedBy { it.first } shouldBe listOf(39 to "second", 40 to "other")
    }
}
