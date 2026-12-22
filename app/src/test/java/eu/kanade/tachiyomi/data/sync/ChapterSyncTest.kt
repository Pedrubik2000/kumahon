package eu.kanade.tachiyomi.data.sync

import chimahon.settings.SharedChapters
import chimahon.settings.SharedChapters.Page
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter

class ChapterSyncTest {
    private fun chapter(id: Long, number: Double, read: Boolean = false, page: Long = 0) =
        Chapter.create().copy(id = id, chapterNumber = number, read = read, lastPageRead = page)

    private fun read(at: Long) = Page(ChapterSync.READ, at)

    @Test
    fun `this device tells its read chapters, open pages and pick`() {
        val title = ChapterSync.title(
            listOf(chapter(1, 1.0, true), chapter(2, 2.0, true), chapter(3, 370.2f.toDouble(), true), chapter(4, 4.0, page = 6), chapter(5, 5.0), chapter(6, -1.0, true), chapter(14, 4.0, page = 8), chapter(12, 2.0, page = 3), chapter(7, 7.0, page = 2), chapter(8, 8.0, page = 5)),
            "Klmanga\t/a/\tb",
            7,
            times = mapOf(4.0 to Page(6, 9000), 8.0 to Page(3, 9000)),
        )
        title shouldBe SharedChapters.Title(
            "1-2,370.2",
            mapOf(4.0 to Page(6, 9000), 7.0 to Page(2, 0), 8.0 to Page(5, 0)),
            "Klmanga\t/a/\tb",
            7,
        )
        ChapterSync.title(listOf(chapter(5, 5.0)), "", 0) shouldBe null
        ChapterSync.title(listOf(chapter(5, 5.0)), "", 0, since = 4)?.since shouldBe 4
    }

    @Test
    fun `read marks add up and the page he turned last wins`() {
        val others = listOf(
            SharedChapters.Title("1-2", mapOf(3.0 to Page(9, 5000), 4.0 to Page(1, 5000), 7.0 to Page(2, 9000), 8.0 to Page(4, 0), 9.0 to Page(4, 0), 10.0 to Page(4, 0))),
            SharedChapters.Title("", mapOf(3.0 to Page(5, 4000))),
        )
        val updates = ChapterSync.updates(
            listOf(chapter(1, 1.0), chapter(2, 2.0, true), chapter(3, 3.0, page = 4), chapter(4, 4.0, page = 8), chapter(5, 5.0), chapter(6, -1.0), chapter(7, 7.0, page = 6), chapter(8, 8.0, page = 1), chapter(9, 9.0, page = 7), chapter(10, 10.0, page = 1)),
            others,
            times = mapOf(4.0 to Page(8, 6000), 7.0 to Page(6, 8000), 10.0 to Page(1, 100)),
        )
        updates.map { Triple(it.id, it.read, it.lastPageRead) } shouldBe
            listOf(Triple(1L, true, null), Triple(3L, null, 9L), Triple(7L, null, 2L), Triple(8L, null, 4L))
    }

    @Test
    fun `mark unread holds against the marks of other devices until someone reads it again`() {
        val echo = SharedChapters.Title("1-3")
        ChapterSync.updates(listOf(chapter(2, 2.0)), listOf(echo), mapOf(2.0 to -10_500L)) shouldBe emptyList()
        val undone = SharedChapters.Title("1,3", marks = mapOf(2.0 to -10_500L))
        ChapterSync.updates(listOf(chapter(2, 2.0, true)), listOf(undone, echo), times = mapOf(2.0 to read(5000)))
            .map { Triple(it.id, it.read, it.lastPageRead) } shouldBe listOf(Triple(2L, false, 0L))
        ChapterSync.updates(listOf(chapter(2, 2.0, true)), listOf(undone, echo))
            .map { it.read } shouldBe listOf(false)
        val later = mapOf(2.0 to read(20_000), 3.0 to read(20_000))
        ChapterSync.updates(listOf(chapter(2, 2.0, true)), listOf(undone, echo), times = later) shouldBe emptyList()
        ChapterSync.ownMarks(listOf(chapter(2, 2.0, true), chapter(3, 3.0, true)), listOf(undone, echo), emptyMap(), later) shouldBe
            mapOf(2.0 to 20_000L)
        ChapterSync.ownMarks(listOf(chapter(2, 2.0, true)), listOf(undone), emptyMap(), mapOf(2.0 to read(5000))) shouldBe emptyMap()
        ChapterSync.ownMarks(listOf(chapter(2, 2.0, true)), listOf(undone), emptyMap(), mapOf(2.0 to Page(4, 20_000))) shouldBe emptyMap()
        val again = SharedChapters.Title("1-3", marks = mapOf(2.0 to 20_000L))
        ChapterSync.updates(listOf(chapter(2, 2.0)), listOf(undone, again)).map { it.read } shouldBe listOf(true)
        ChapterSync.readMarks(ChapterSync.saveMarks(mapOf(2.0 to -10_500L, 370.2 to 7L))) shouldBe mapOf(2.0 to -10_500L, 370.2 to 7L)
        ChapterSync.readTimes(ChapterSync.saveTimes(mapOf(370.2 to Page(3, 7), 2.0 to read(9)))) shouldBe mapOf(370.2 to Page(3, 7), 2.0 to read(9))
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
