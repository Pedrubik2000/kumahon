package chimahon.releases

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlinx.coroutines.async
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class ReleasesPcTest {
    private val day = LocalDate.parse("2026-12-14")
    private fun series(last: Int, auto: Boolean? = null, status: WatchStatus = WatchStatus.READING) = WatchedSeries(1, "t", null, last, status, auto)
    private fun row(vol: Int) = VolumeRow(1, vol, day, VolState.ON_SOURCES, null, day, day)

    @Test
    fun `auto-fetch is on only while he is up to date, an explicit choice wins`() {
        assertTrue(AutoFetchPlan.autoOn(series(12), listOf(row(13))))
        assertFalse(AutoFetchPlan.autoOn(series(10), listOf(row(13))))
        assertTrue(AutoFetchPlan.autoOn(series(10, auto = true), listOf(row(13))))
        assertFalse(AutoFetchPlan.autoOn(series(12, auto = false), listOf(row(13))))
        assertFalse(AutoFetchPlan.autoOn(series(0), listOf(row(1))))
        assertFalse(AutoFetchPlan.autoOn(series(12, status = WatchStatus.PLAN), emptyList()))
        assertTrue(AutoFetchPlan.autoOn(series(12), emptyList()))
        assertFalse(AutoFetchPlan.autoOn(null))
    }

    private val utc = ZoneOffset.UTC as ZoneId
    private fun at(s: String) = LocalDateTime.parse(s)
    private fun ms(s: String) = at(s).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Test
    fun `the first run is a full one, then daily after nine, weekly after seven days`() {
        assertEquals("weekly", ReleaseSchedule.due(RunLog(), at("2026-12-14T08:00:00"), utc))
        val log = RunLog(fullAt = ms("2026-12-13T10:00:00"), dailyAt = ms("2026-12-13T10:00:00"))
        assertNull(ReleaseSchedule.due(log, at("2026-12-14T08:59:00"), utc))
        assertEquals("daily", ReleaseSchedule.due(log, at("2026-12-14T09:00:00"), utc))
        assertNull(ReleaseSchedule.due(log.copy(dailyAt = ms("2026-12-14T09:05:00")), at("2026-12-14T20:00:00"), utc))
        assertEquals("weekly", ReleaseSchedule.due(log.copy(fullAt = ms("2026-12-07T09:00:00")), at("2026-12-14T09:00:00"), utc))
    }

    @Test
    fun `run log survives a restart and a bad file is kept aside`(@TempDir dir: File) {
        val f = File(dir, "releases/runs.json")
        RunLogStore(f).update { it.copy(fullAt = 5, seen = "2026-12-14") }
        assertEquals(5L, RunLogStore(f).get().fullAt)
        assertEquals(day, RunLogStore(f).get().seenDay)
        f.writeText("{broken")
        val again = RunLogStore(f) { 9 }
        assertEquals(RunLog(), again.get())
        assertEquals("{broken", File(dir, "releases/runs.json.bad-9").readText())
    }

    @Test
    fun `the release store saves the watch list and keeps an unreadable file aside`(@TempDir dir: File) {
        val f = File(dir, "releases/releases.json")
        val logs = mutableListOf<String>()
        ReleaseStore(f).update { it.copy(series = listOf(series(12, auto = true)), rows = listOf(row(13)), fetchDay = day, fetchCount = 2) }
        val back = ReleaseStore(f).get()
        assertEquals(listOf(series(12, auto = true)), back.series)
        assertEquals(2, back.fetchCount)
        f.writeText("not json")
        val s = ReleaseStore(f) { logs += it }
        assertEquals(ReleaseState(), s.get())
        assertTrue(dir.walkTopDown().any { it.name.startsWith("releases.json.bad-") && it.readText() == "not json" })
        assertEquals(1, logs.size)
    }

    @Test
    fun `a failed run waits one, two, four hours, then the next nine o'clock`() {
        val base = ms("2026-12-14T10:00:00")
        fun log(n: Int) = RunLog(fullAt = ms("2026-12-13T10:00:00"), dailyAt = ms("2026-12-14T09:30:00"), failedAt = base, failures = n)
        assertNull(ReleaseSchedule.due(log(1), at("2026-12-14T10:59:00"), utc))
        assertEquals(null, ReleaseSchedule.due(log(2), at("2026-12-14T11:59:00"), utc))
        assertNull(ReleaseSchedule.due(log(3), at("2026-12-14T13:59:00"), utc))
        assertNull(ReleaseSchedule.due(log(4), at("2026-12-15T08:59:00"), utc))
        assertEquals("daily", ReleaseSchedule.due(log(4), at("2026-12-15T09:00:00"), utc))
        assertEquals("daily", ReleaseSchedule.due(log(1).copy(dailyAt = ms("2026-12-13T09:30:00")), at("2026-12-14T11:00:00"), utc))
    }

    @Test
    fun `a bad releases file is set aside once and the store writes again`(@TempDir dir: File) {
        val f = File(dir, "releases.json")
        f.writeText("{broken")
        val s = ReleaseStore(f)
        s.update { it.copy(fetchCount = 1) }
        s.update { it.copy(fetchCount = 2) }
        assertEquals(2, ReleaseStore(f).get().fetchCount)
    }

    @Test
    fun `a run with an empty AniList list keeps the stored watch list`(@TempDir dir: File) {
        val s = ReleaseStore(File(dir, "releases.json"))
        s.update { it.copy(series = listOf(series(12, auto = true))) }
        val failed = runCatching { ReleaseRun.applyChunk(s, java.time.Instant.now(), emptyList(), emptyMap(), setOf(1L), emptyMap(), emptyMap(), emptyMap(), emptyMap()) }
        assertTrue(failed.isFailure)
        assertEquals(listOf(series(12, auto = true)), ReleaseStore(File(dir, "releases.json")).get().series)
    }

    @Test
    fun `only one check runs at a time`() = kotlinx.coroutines.runBlocking {
        val scope = this
        val one = OneAtATime()
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        val first = scope.async { one.tryRun { release.await(); "ran" } }
        kotlinx.coroutines.yield()
        assertNull(one.tryRun { "second" })
        release.complete(Unit)
        assertEquals("ran", first.await())
        assertEquals("again", one.tryRun { "again" })
    }

    @Test
    fun `on the PC a title off the tablet needs a file here unless the switch is on`() {
        val rows = listOf(row(13))
        assertFalse(AutoFetchPlan.pcOn(series(12), rows, hasFileHere = false))
        assertTrue(AutoFetchPlan.pcOn(series(12), rows, hasFileHere = true))
        assertTrue(AutoFetchPlan.pcOn(series(12, auto = true), rows, hasFileHere = false))
        assertFalse(AutoFetchPlan.pcOn(series(12, auto = false), rows, hasFileHere = true))
        assertFalse(AutoFetchPlan.pcOn(series(10), rows, hasFileHere = true))
    }
}
