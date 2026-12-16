package kumahon.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.EncodedImageFormat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class StatsModelTest {
    @TempDir lateinit var dir: File
    private val zone: ZoneId = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 16)

    private fun at(daysAgo: Long, hour: Int = 20) = today.minusDays(daysAgo).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private fun s(daysAgo: Long, series: String, minutes: Long, chars: Int, volume: String = "v1") =
        ReadingSession(at(daysAgo), series, volume, at(daysAgo) + minutes * 60_000, minutes * 60_000, chars, 10)

    private val sample = listOf(
        s(0, "hanako", 30, 3000), s(1, "hanako", 60, 5000, "v2"), s(2, "frieren", 20, 1000),
        s(10, "frieren", 40, 2000), s(11, "hanako", 10, 500), s(12, "hanako", 10, 500), s(13, "hanako", 10, 500), s(200, "nana", 90, 9000),
    )

    @Test fun rangesTotalsAndSpeed() {
        val week = summarize(sample, StatsRange.WEEK, today, zone)
        assertEquals(110 * 60_000L, week.ms)
        assertEquals(9000, week.chars)
        assertEquals(3, week.sessions)
        assertEquals(9000L * 60 / 110, week.charsPerHour)
        assertEquals(listOf("hanako", "frieren"), week.titles.map { it.series })
        assertEquals(8, summarize(sample, StatsRange.ALL, today, zone).sessions)
        assertEquals(7, summarize(sample, StatsRange.MONTH, today, zone).sessions)
        assertNull(summarize(listOf(s(0, "x", 0, 0)), StatsRange.ALL, today, zone).charsPerHour)
    }

    @Test fun streakCountsFromTodayOrYesterday() {
        val week = summarize(sample, StatsRange.WEEK, today, zone)
        assertEquals(3, week.streak)
        assertEquals(4, week.longest)
        assertEquals(2, streaks(setOf(today.minusDays(1), today.minusDays(2)), today).first)
        assertEquals(0, streaks(setOf(today.minusDays(2)), today).first)
    }

    @Test fun lastFourteenDays() {
        val d = summarize(sample, StatsRange.WEEK, today, zone).days
        assertEquals(14, d.size)
        assertEquals(today, d.last().first)
        assertEquals(30 * 60_000L, d.last().second)
        assertEquals(10 * 60_000L, d.first().second)
    }

    @Test fun durations() {
        assertEquals("0m", duration(20_000))
        assertEquals("59m", duration(59 * 60_000))
        assertEquals("1h 50m", duration(110 * 60_000))
    }

    @Test fun statsShots() {
        val out = System.getProperty("kumahon.shots")?.takeIf { it.isNotBlank() }?.let { File(it) }
        val f = File(dir, "reading-sessions.json")
        f.writeText(org.json.JSONArray(sample.map { it.json() }).toString())
        for ((name, part) in listOf("pc-stats-overview.png" to StatsPart.OVERVIEW, "pc-stats-sessions.png" to StatsPart.SESSIONS, "pc-stats-empty.png" to null)) {
            val log = if (part == null) ReadingLog(File(dir, "none.json")) else ReadingLog(f)
            val scene = ImageComposeScene(1720, 1080, Density(1f)) { StatsScreen(log, today, zone, part ?: StatsPart.OVERVIEW) }
            try {
                var image = scene.render(0)
                for (i in 1..5) { Thread.sleep(50); image = scene.render(i * 100_000_000L) }
                val bytes = image.encodeToData(EncodedImageFormat.PNG)!!.bytes
                out?.let { it.mkdirs(); File(it, name).writeBytes(bytes) }
                assertTrue(bytes.size > 5_000)
            } finally { scene.close() }
        }
    }
}
