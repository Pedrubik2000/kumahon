package eu.kanade.tachiyomi.ui.glass.title

import eu.kanade.tachiyomi.data.mangadex.VolumeCovers
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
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
}
