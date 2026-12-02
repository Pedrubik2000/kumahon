package eu.kanade.tachiyomi.ui.glass.title

import eu.kanade.tachiyomi.ui.glass.downloads.Cell
import eu.kanade.tachiyomi.ui.glass.downloads.GlassDownloads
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

    @Test
    fun `a volume marked unread below AniList progress becomes Resume, a started one still wins`() {
        val v2 = LocalVolume(12L, 2, read = false, lastPageRead = 0)
        val v5 = LocalVolume(15L, 5, read = false, lastPageRead = 0)
        val v3 = LocalVolume(13L, 3, read = false, lastPageRead = 0)
        GlassTitleState.primary(listOf(v2, v5), 4, 10, emptySet()) shouldBe Primary.Resume(v5)
        GlassTitleState.primary(listOf(v2, v5), 4, 10, emptySet(), setOf(12L)) shouldBe Primary.Resume(v2)
        GlassTitleState.primary(listOf(v3, v2, v5), 4, 10, emptySet(), setOf(13L, 12L)) shouldBe Primary.Resume(v2)
        val started = v5.copy(lastPageRead = 7)
        GlassTitleState.primary(listOf(v2, started), 4, 10, emptySet(), setOf(12L)) shouldBe Primary.Resume(started)
    }

    @Test
    fun `Downloads cells show a volume marked unread as here, not read`() {
        GlassDownloads.cells(4, 3, setOf(2), emptyList())[1] shouldBe Cell.READ
        GlassDownloads.cells(4, 3, setOf(2), emptyList(), markedUnread = setOf(2))[1] shouldBe Cell.HERE
    }
}
