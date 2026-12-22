package eu.kanade.tachiyomi.data.sync

import chimahon.settings.SharedChapters
import chimahon.settings.SharedChapters.Page
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter

class ChapterSyncTest {
    private fun chapter(id: Long, number: Double, read: Boolean = false, page: Long = 0, at: Long = 0) =
        Chapter.create().copy(id = id, chapterNumber = number, read = read, lastPageRead = page, lastModifiedAt = at)

    @Test
    fun `this device tells its read chapters, open pages and pick`() {
        val title = ChapterSync.title(
            listOf(chapter(1, 1.0, true), chapter(2, 2.0, true), chapter(3, 370.2f.toDouble(), true), chapter(4, 4.0, page = 6, at = 9), chapter(5, 5.0), chapter(6, -1.0, true), chapter(14, 4.0, page = 8, at = 5), chapter(12, 2.0, page = 3)),
            "Klmanga\t/a/\tb",
            7,
        )
        title shouldBe SharedChapters.Title("1-2,370.2", mapOf(4.0 to Page(6, 9000)), "Klmanga\t/a/\tb", 7)
        ChapterSync.title(listOf(chapter(5, 5.0)), "", 0) shouldBe null
        ChapterSync.title(listOf(chapter(5, 5.0)), "", 0, since = 4)?.since shouldBe 4
    }

    @Test
    fun `read marks add up and the newest page wins`() {
        val others = listOf(
            SharedChapters.Title("1-2", mapOf(3.0 to Page(9, 5000), 4.0 to Page(1, 5000), 7.0 to Page(2, 9000))),
            SharedChapters.Title("", mapOf(3.0 to Page(5, 4000))),
        )
        val updates = ChapterSync.updates(
            listOf(chapter(1, 1.0), chapter(2, 2.0, true), chapter(3, 3.0, page = 4), chapter(4, 4.0, page = 8, at = 6), chapter(5, 5.0), chapter(6, -1.0), chapter(7, 7.0, page = 6, at = 8)),
            others,
        )
        updates.map { Triple(it.id, it.read, it.lastPageRead) } shouldBe
            listOf(Triple(1L, true, null), Triple(3L, null, 9L), Triple(7L, null, 2L))
    }

    @Test
    fun `mark unread holds against the marks of other devices until someone reads it again`() {
        val echo = SharedChapters.Title("1-3")
        ChapterSync.updates(listOf(chapter(2, 2.0, at = 10)), listOf(echo), mapOf(2.0 to -10_500L)) shouldBe emptyList()
        val undone = SharedChapters.Title("1,3", marks = mapOf(2.0 to -10_500L))
        ChapterSync.updates(listOf(chapter(2, 2.0, true, at = 5)), listOf(undone, echo))
            .map { Triple(it.id, it.read, it.lastPageRead) } shouldBe listOf(Triple(2L, false, 0L))
        ChapterSync.updates(listOf(chapter(2, 2.0, true, at = 20)), listOf(undone, echo)) shouldBe emptyList()
        ChapterSync.ownMarks(listOf(chapter(2, 2.0, true, at = 20), chapter(3, 3.0, true, at = 20)), listOf(undone, echo), emptyMap()) shouldBe
            mapOf(2.0 to 20_000L)
        ChapterSync.ownMarks(listOf(chapter(2, 2.0, true, at = 5)), listOf(undone), emptyMap()) shouldBe emptyMap()
        val again = SharedChapters.Title("1-3", marks = mapOf(2.0 to 20_000L))
        ChapterSync.updates(listOf(chapter(2, 2.0, at = 11)), listOf(undone, again)).map { it.read } shouldBe listOf(true)
        ChapterSync.readMarks(ChapterSync.saveMarks(mapOf(2.0 to -10_500L, 370.2 to 7L))) shouldBe mapOf(2.0 to -10_500L, 370.2 to 7L)
    }

    @Test
    fun `after a series was corrected the marks of the old series stay out`() {
        val wrong = SharedChapters.Title("1-50")
        val right = SharedChapters.Title("1-2", since = 900)
        SharedChapters.current(listOf(wrong, right), 0) shouldBe listOf(right)
        SharedChapters.current(listOf(wrong), 900) shouldBe emptyList()
        SharedChapters.current(listOf(wrong), 0) shouldBe listOf(wrong)
    }
}
