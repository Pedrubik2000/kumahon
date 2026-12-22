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
        groups.keys.toList() shouldBe listOf(0, 2, 1)
        groups.getValue(0).map { it.chapterNumber } shouldBe listOf(4.0, 2.0)
        groups.getValue(2).map { it.chapterNumber } shouldBe listOf(3.0, 2.5)
        groups.values.flatten().size shouldBe chapters.size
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
            "down:ダンダダン", "other:ダンダダン", "other:Dandadan", "stale:ダンダダン", "stale:Dandadan", "good:ダンダダン",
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
}
