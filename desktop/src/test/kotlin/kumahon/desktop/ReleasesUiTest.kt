package kumahon.desktop

import chimahon.releases.EventKind
import chimahon.releases.ReleaseEvent
import chimahon.releases.VolState
import chimahon.releases.VolumeRow
import chimahon.releases.WatchedSeries
import eu.kanade.tachiyomi.ui.glass.releases.ReleaseItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDate

class ReleasesUiTest {
    private val today = LocalDate.parse("2026-12-14")
    private fun item(state: VolState, date: LocalDate?, fetchSource: String? = null, source: String? = null) =
        ReleaseItem(WatchedSeries(1, "t", null, 12), VolumeRow(1, 13, date, state, source, today, today, null, emptyMap(), fetchSource), false)

    @Test
    fun `a row says what it waits for in the tablet's words`() {
        assertEquals("announced · tomorrow", stateLine(item(VolState.ANNOUNCED, today.plusDays(1)), today))
        assertEquals("announced · in 5 days", stateLine(item(VolState.ANNOUNCED, today.plusDays(5)), today))
        assertEquals("on X3DL · ready to fetch", stateLine(item(VolState.ON_SOURCES, today.minusDays(2), "X3DL"), today))
        assertEquals("out · 3 days ago · date from Kodansha", stateLine(item(VolState.RELEASED, today.minusDays(3), source = "Kodansha"), today))
        assertEquals("out · waiting for sources", stateLine(item(VolState.RELEASED, today), today))
        assertEquals("no date announced yet", stateLine(item(VolState.ANNOUNCED, null), today))
    }

    @Test
    fun `news lines name the title and the volume`() {
        assertEquals("Berserk · Vol. 42 is out today", eventLine(ReleaseEvent(EventKind.OUT_TODAY, 1, 42), "Berserk", today))
        assertEquals("Berserk · Vol. 42 is on Excnn", eventLine(ReleaseEvent(EventKind.ON_SOURCES, 1, 42, "Excnn"), "Berserk", today))
        assertEquals("Berserk · Vol. 42 date changed: Jan 9, 2027", eventLine(ReleaseEvent(EventKind.DATE_CHANGED, 1, 42, newDate = LocalDate.parse("2027-01-09")), "Berserk", today))
    }
}
