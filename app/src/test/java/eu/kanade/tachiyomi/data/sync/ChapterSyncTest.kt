package eu.kanade.tachiyomi.data.sync

import chimahon.settings.SharedChapters
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter

class ChapterSyncTest {
    private fun chapter(id: Long, number: Double, read: Boolean = false, page: Long = 0) =
        Chapter.create().copy(id = id, chapterNumber = number, read = read, lastPageRead = page)

    @Test
    fun `this device tells its read chapters, open pages and pick`() {
        val title = ChapterSync.title(
            listOf(chapter(1, 1.0, true), chapter(2, 2.0, true), chapter(3, 370.2f.toDouble(), true), chapter(4, 4.0, page = 6), chapter(5, 5.0), chapter(6, -1.0, true), chapter(14, 4.0, page = 2), chapter(12, 2.0, page = 3)),
            "Klmanga\t/a/\tb",
            7,
        )
        title shouldBe SharedChapters.Title("1-2,370.2", mapOf(4.0 to 6), "Klmanga\t/a/\tb", 7)
        ChapterSync.title(listOf(chapter(5, 5.0)), "", 0) shouldBe null
    }

    @Test
    fun `marks from other devices only add`() {
        val others = listOf(SharedChapters.Title("1-2", mapOf(3.0 to 9, 4.0 to 1)), SharedChapters.Title("", mapOf(3.0 to 5)))
        val updates = ChapterSync.updates(
            listOf(chapter(1, 1.0), chapter(2, 2.0, true), chapter(3, 3.0, page = 4), chapter(4, 4.0, page = 8), chapter(5, 5.0), chapter(6, -1.0)),
            others,
        )
        updates.map { Triple(it.id, it.read, it.lastPageRead) } shouldBe listOf(Triple(1L, true, null), Triple(3L, null, 9L))
    }
}
