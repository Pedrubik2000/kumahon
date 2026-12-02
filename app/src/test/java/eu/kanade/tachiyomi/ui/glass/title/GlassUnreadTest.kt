package eu.kanade.tachiyomi.ui.glass.title

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class GlassUnreadTest {
    @Test
    fun `a file below AniList progress shows unread once marked unread by hand, and Select read skips it`() {
        val vols = listOf(LocalVolume(1L, 2, read = false, lastPageRead = 0))
        GlassTitleState.cells(5, vols, emptyMap(), readUpTo = 4)[1].state shouldBe VolState.READ
        val cells = GlassTitleState.cells(5, vols, emptyMap(), readUpTo = 4, markedUnread = setOf(1L))
        cells[1].state shouldBe VolState.HERE
        GlassTitleState.selectRead(GlassTitleState.cells(5, vols, emptyMap(), readUpTo = 4), 4, null) shouldBe setOf(2)
        GlassTitleState.selectRead(cells, 4, null) shouldBe emptySet()
        GlassTitleState.cells(5, listOf(LocalVolume(1L, 2, read = true, lastPageRead = 0)), emptyMap(), readUpTo = 4)[1].state shouldBe VolState.READ
    }
}
