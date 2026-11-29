package mihon.feature.stats.anki

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class OwnCardsBackfillTest {
    private val zone = ZoneId.of("America/New_York")
    private fun at(day: Int, hour: Int) = ZonedDateTime.of(2026, 11, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun `own cards are grouped by the local day they were made, later ones are left out`() {
        val start = at(29, 9)
        OwnCardsBackfill.perDay(listOf(at(27, 23), at(28, 0), at(28, 13), at(29, 8), at(29, 10), 0), start, zone) shouldBe
            mapOf("2026-11-27" to 1, "2026-11-28" to 2, "2026-11-29" to 1)
    }

    @Test
    fun `a day is brought up to its own cards, never above what was already counted`() {
        val own = mapOf("2026-11-24" to 3, "2026-11-25" to 2, "2026-11-26" to 4)
        // the 24th went to AnkiDroid too and was counted then; the 25th has one counted; the 26th none
        OwnCardsBackfill.missing(own, mapOf("2026-11-24" to 5, "2026-11-25" to 1)) shouldBe
            mapOf("2026-11-25" to 1, "2026-11-26" to 4)
        // a second run after the first one adds nothing
        OwnCardsBackfill.missing(own, mapOf("2026-11-24" to 5, "2026-11-25" to 2, "2026-11-26" to 4)) shouldBe emptyMap()
    }
}
