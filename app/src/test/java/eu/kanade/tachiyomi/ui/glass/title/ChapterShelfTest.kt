package eu.kanade.tachiyomi.ui.glass.title

import eu.kanade.tachiyomi.data.mangadex.VolumeCovers
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.runBlocking
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.IOException
import tachiyomi.domain.chapter.model.Chapter

class ChapterShelfTest {
    @Test
    fun `older unmapped half chapters follow volumes while new chapters and mapped extras keep their places`() {
        val chapters = listOf(24.0, 26.0, 26.5, 27.0, 27.5, 28.0, 28.5, 29.0).map {
            Chapter.create().copy(chapterNumber = it, read = it == 26.0)
        }
        val groups = chapterGroups(chapters, mapOf(26.0 to 4, 27.0 to 4, 27.5 to 4, 28.0 to 4))
        groups.keys.toList() shouldBe listOf(-3, 4, EXTRAS)
        groups.getValue(EXTRAS).single().number shouldBe 26.5
        groups.getValue(-3).map { it.number } shouldBe listOf(29.0, 28.5, 24.0)
        groups.getValue(4).first().number shouldBe 28.0
        openGroup(groups) shouldBe 4
        chapterGroups(chapters, emptyMap()).keys.toList() shouldBe listOf(-3)
    }

    @Test
    fun `chapter mode respects gaps and keeps partial chapters`() {
        val ch = Chapter.create().copy(id = 1, chapterNumber = 221.0)
        val later = ch.copy(id = 2, chapterNumber = 222.0)
        val partial = ch.copy(lastPageRead = 4)
        continueChapter(listOf(ch), null, 0) shouldBe null
        continueChapter(listOf(ch, later), null, 220) shouldBe ch
        continueChapter(listOf(later), null, 220) shouldBe null
        continueChapter(listOf(partial, later), null, 220) shouldBe partial
        continueChapter(listOf(ch.copy(read = true), later), null, 0) shouldBe later
        continueChapter(listOf(ch.copy(read = true), later.copy(chapterNumber = 223.0)), null, 0) shouldBe null
    }

    @Test
    fun `only the verified series gets story labels and both scans retain their own progress`() {
        fun story(n: Double) = extraStory(132029, "Manga Rw", "/manga/ダンダダン/1424", n)
        val copies = listOf(26.5, 30.5, 41.5, 61.5).mapIndexed { index, n ->
            Chapter.create().copy(id = index.toLong(), chapterNumber = n, lastPageRead = index.toLong())
        }.groupBy { story(it.number) }
        copies.keys.toList() shouldBe listOf(ExtraStory.KICK_THE_CAN, ExtraStory.LOVE, ExtraStory.GOD)
        copies.getValue(ExtraStory.KICK_THE_CAN).map { it.id to it.lastPageRead } shouldBe listOf(0L to 0L, 2L to 2L)
        extraStory(132029, "KissRaw", "/1424", 26.5) shouldBe null
        extraStory(132029, "Manga Rw", "/another", 26.5) shouldBe null
        extraStory(1, "Manga Rw", "/1424", 26.5) shouldBe null
    }

    @Test
    fun `keep unmapped and conflicting chapters visible above confirmed volumes`() {
        val mapping = VolumeCovers.parseChapterVolumes(
            """{"volumes":{
                "none":{"chapters":{"4":{},"3":{}}},
                "1":{"chapters":{"1":{},"2":{}}},
                "2":{"chapters":{"2":{},"2.5":{},"3":{}}}
            }}""",
        )
        val chapters = listOf(1.0, 2.0, 2.5, 3.0, 4.0).map { Chapter.create().copy(chapterNumber = it) }
        val groups = chapterGroups(chapters, mapping)
        groups.keys.toList() shouldBe listOf(-1, 2, 1)
        groups.getValue(-1).map { it.chapterNumber } shouldBe listOf(4.0, 2.0)
        groups.getValue(2).map { it.chapterNumber } shouldBe listOf(3.0, 2.5)
        groups.values.flatten().size shouldBe chapters.size
    }

    @Test
    fun `chapters without a volume fold in blocks of ten and the block to read next is the open one`() {
        fun chapter(number: Double, read: Boolean = false, page: Long = 0) =
            Chapter.create().copy(chapterNumber = number, read = read, lastPageRead = page)
        val chapters = (1..25).map { chapter(it.toDouble(), read = it <= 10) } + chapter(10.5) + chapter(-1.0) + chapter(0.0)
        val groups = chapterGroups(chapters, mapOf(1.0 to 1, 2.0 to 1))
        groups.keys.toList() shouldBe listOf(-3, -2, -1, 0, 1)
        groups.getValue(-3).map { it.chapterNumber } shouldBe listOf(25.0, 24.0, 23.0, 22.0, 21.0)
        groups.getValue(-2).first().chapterNumber shouldBe 20.0
        groups.getValue(-2).last().chapterNumber shouldBe 11.0
        groups.getValue(-1).first().chapterNumber shouldBe 10.5
        groups.getValue(-1).last().chapterNumber shouldBe 0.0
        groups.getValue(0).single().chapterNumber shouldBe -1.0
        openGroup(groups) shouldBe -1
        openGroup(chapterGroups((1..25).map { chapter(it.toDouble()) }, emptyMap())) shouldBe -3
        openGroup(chapterGroups((1..25).map { chapter(it.toDouble(), read = true) }, emptyMap())) shouldBe -3
        openGroup(chapterGroups((1..25).map { chapter(it.toDouble(), page = if (it == 4) 6 else 0) }, emptyMap())) shouldBe -1
        statsHomeId(7, 3, listOf(9, 7)) shouldBe 3L
        statsHomeId(9, null, listOf(9, 7)) shouldBe 7L
        statsHomeId(9, null, emptyList()) shouldBe 9L
    }

    private fun series(name: String) = SManga.create().apply {
        url = "/$name"
        title = name
    }

    private val chapter = listOf(SChapter.create())

    @Test
    fun `take the first source in order that has the exact title and chapters`(): Unit = runBlocking {
        val asked = mutableListOf<String>()
        val hit = lookUp(
            listOf("down", "other", "stale", "good", "never"),
            listOf("ダンダダン", "Dandadan"),
            false,
            { source, title ->
                asked += "$source:$title"
                when (source) {
                    "down" -> throw IOException()
                    "other" -> listOf(series("ダンダダン 外伝"))
                    "stale" -> if (title == "Dandadan") listOf(series("DANDADAN")) else emptyList()
                    else -> listOf(series("ダンダダン"), series("ダンダダン カラー版"))
                }
            },
            { source, _ -> if (source == "stale") emptyList() else chapter },
        ) as Lookup.Hit
        hit.source shouldBe "good"
        hit.series.title shouldBe "ダンダダン"
        asked shouldBe listOf(
            "down:ダンダダン", "down:Dandadan", "other:ダンダダン", "other:Dandadan", "stale:ダンダダン", "stale:Dandadan",
            "good:ダンダダン",
        )
    }

    @Test
    fun `ask when no title is exact and tell a dead network from no result`(): Unit = runBlocking {
        val ask = lookUp(
            listOf("a", "b"), listOf("x"), false,
            { source, _ -> if (source == "a") emptyList() else listOf(series("x 2"), series("x 3")) },
            { _, _ -> chapter },
        ) as Lookup.Ask
        ask.source shouldBe "b"
        ask.series.map { it.title } shouldBe listOf("x 2", "x 3")
        val wrong = lookUp(listOf("a"), listOf("x"), true, { _, _ -> listOf(series("x")) }, { _, _ -> chapter })
        (wrong as Lookup.Ask).series.single().title shouldBe "x"
        lookUp(listOf("a"), listOf("x"), false, { _, _ -> emptyList() }, { _, _ -> chapter }) shouldBe Lookup.Nothing
        lookUp(listOf("a"), listOf("x"), false, { _, _ -> throw IOException() }, { _, _ -> chapter }) shouldBe Lookup.Down
    }

    @Test
    fun `a saved pick reads back and a broken one is ignored`() {
        val pick = ChapterPick("Klmanga", "/manga-raw/d/", "ダンダダン")
        ChapterPick.read(pick.save()) shouldBe pick
        ChapterPick.read(ChapterPick("Klmanga").save()) shouldBe ChapterPick("Klmanga")
        ChapterPick.read("") shouldBe null
        ChapterPick.read("a\tb") shouldBe null
    }

    @Test
    fun `read marks and the furthest page follow a chapter to another source`() {
        fun chapter(id: Long, number: Double, read: Boolean = false, page: Long = 0) =
            Chapter.create().copy(id = id, chapterNumber = number, read = read, lastPageRead = page)
        val updates = mergedMarks(
            listOf(chapter(1, 1.0), chapter(2, 2.0, page = 3), chapter(3, 3.0, read = true), chapter(4, 4.0), chapter(5, -1.0)),
            listOf(chapter(11, 1.0, read = true, page = 18), chapter(12, 2.0, page = 7), chapter(13, 3.0, page = 2), chapter(15, -1.0, read = true)),
        )
        updates.map { Triple(it.id, it.read, it.lastPageRead) } shouldBe listOf(Triple(1L, true, 0L), Triple(2L, false, 7L))
    }

    @Test
    fun `moving a source rewrites the saved order and the ends stay put`() {
        val saved = eu.kanade.tachiyomi.ui.glass.settings.movedName(listOf("a", "b", "c"), 2, -1)
        saved shouldBe "a\nc\nb"
        eu.kanade.tachiyomi.ui.glass.settings.movedName(listOf("a", "b"), 0, -1) shouldBe "a\nb"
    }

    @Test
    fun `the volume grouping is kept for a visit without network`() {
        val mapping = mapOf(1.0 to 1, 2.5 to 1, 220.0 to 22)
        readVolumes(saveVolumes(mapping)) shouldBe mapping
        readVolumes("") shouldBe emptyMap()
        readVolumes("x=1;2=y;3.0=4") shouldBe mapOf(3.0 to 4)
    }

    @Test
    fun `resume follows the chosen source only when chapter and progress match`() {
        val last = Chapter.create().copy(id = 1, mangaId = 1, chapterNumber = 220.0, lastPageRead = 9)
        val chosen = last.copy(id = 2, mangaId = 2)
        resumeCopy(last, listOf(chosen)) shouldBe chosen
        resumeCopy(last, listOf(chosen.copy(chapterNumber = 221.0))) shouldBe last
        resumeCopy(last, listOf(chosen.copy(lastPageRead = 5))) shouldBe last
        resumeCopy(last, listOf(chosen.copy(read = true))) shouldBe last
        resumeCopy(last, emptyList()) shouldBe last
    }

    @Test
    fun `continue opens the chapter last read, or the next one when it is finished`() {
        fun chapter(id: Long, number: Double, read: Boolean = false) =
            Chapter.create().copy(id = id, chapterNumber = number, read = read)
        val chapters = listOf(chapter(3, 220.0), chapter(2, 219.5, read = true), chapter(1, 219.0, read = true))
        resumeAt(chapters, 3)?.id shouldBe 3L
        resumeAt(chapters, 1)?.id shouldBe 2L
        resumeAt(chapters, 2)?.id shouldBe 3L
        resumeAt(listOf(chapter(1, 1.0, read = true)), 1) shouldBe null
        resumeAt(chapters, 9) shouldBe null
    }

    @Test
    fun `a decimal chapter kept as a float still reads 370 point 2 and finds its volume`() {
        val chapter = Chapter.create().copy(chapterNumber = 370.2f.toDouble())
        chapter.numberText() shouldBe "370.2"
        chapterGroups(listOf(chapter), mapOf(370.2 to 41)).keys.single() shouldBe 41
        Chapter.create().copy(chapterNumber = 220.0).numberText() shouldBe "220"
    }

    @Test
    fun `a search that fails after another gave results still offers those results`(): Unit = runBlocking {
        val ask = lookUp(
            listOf("a"), listOf("x", "y"), false,
            { _, title -> if (title == "x") listOf(series("x 2"), series("x 3")) else throw IOException() },
            { _, _ -> chapter },
        ) as Lookup.Ask
        ask.series.map { it.title } shouldBe listOf("x 2", "x 3")
    }

    @Test
    fun `a title is marked only when the source has a chapter above the last one seen`() {
        ChapterNews.isNew("220.0", "221.0") shouldBe true
        ChapterNews.isNew("220.0", "220.5") shouldBe true
        ChapterNews.isNew("220.0", "220.0") shouldBe false
        ChapterNews.isNew("221.0", "220.0") shouldBe false
        ChapterNews.isNew("", "221.0") shouldBe false
        ChapterNews.isNew("220.0", "") shouldBe false
    }

    @Test
    fun `a title has chapters left while one after the last opened is unread`() {
        fun chapter(number: Double, read: Boolean = false, page: Long = 0) =
            Chapter.create().copy(chapterNumber = number, read = read, lastPageRead = page)
        chaptersLeft(listOf(chapter(1.0, true), chapter(2.0, true), chapter(3.0))) shouldBe true
        chaptersLeft(listOf(chapter(1.0), chapter(2.0, true), chapter(3.0, true))) shouldBe false
        chaptersLeft(listOf(chapter(1.0), chapter(2.0, page = 4))) shouldBe true
        chaptersLeft(listOf(chapter(1.0), chapter(2.0))) shouldBe false
    }
}
