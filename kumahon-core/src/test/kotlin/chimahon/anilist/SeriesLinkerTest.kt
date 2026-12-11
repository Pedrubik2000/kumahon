package chimahon.anilist

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

class SeriesLinkerTest {
    private fun linker(vararg found: SeriesLinker.Found) = SeriesLinker { found.toList() }

    @Test
    fun `an exact title in any of the three spellings links`(): Unit = runBlocking {
        val found = SeriesLinker.Found(101, listOf("地縛少年花子くん", "Jibaku Shounen Hanako-kun", "Toilet-Bound Hanako-kun"))
        linker(found).idFor("地縛少年 花子くん") shouldBe 101L
        linker(found).idFor("Jibaku Shounen Hanako-kun") shouldBe 101L
        linker(found).idFor("toilet bound hanako kun") shouldBe 101L
    }

    @Test
    fun `a volume or bracket suffix on the folder name does not matter`(): Unit = runBlocking {
        linker(SeriesLinker.Found(7, listOf("Frieren"))).idFor("Frieren (Digital)") shouldBe 7L
        var asked = ""
        SeriesLinker { asked = it; listOf(SeriesLinker.Found(7, listOf("Frieren"))) }.idFor("[Group] Frieren (Digital)") shouldBe 7L
        asked shouldBe "Frieren"
    }

    @Test
    fun `a title that is all brackets still links`(): Unit = runBlocking {
        linker(SeriesLinker.Found(3, listOf("【推しの子】"))).idFor("【推しの子】") shouldBe 3L
    }

    @Test
    fun `an AniList edition in brackets is not the plain series`(): Unit = runBlocking {
        linker(SeriesLinker.Found(9, listOf("Frieren (Colored)"))).idFor("Frieren") shouldBe null
    }

    @Test
    fun `a near title is never guessed`(): Unit = runBlocking {
        linker(SeriesLinker.Found(5, listOf("Frieren: Beyond Journey's End"))).idFor("Frieren") shouldBe null
        linker(SeriesLinker.Found(5, listOf("Frieren 2"))).idFor("Frieren") shouldBe null
    }

    @Test
    fun `two different series with the same title are not guessed`(): Unit = runBlocking {
        linker(SeriesLinker.Found(1, listOf("Gantz")), SeriesLinker.Found(2, listOf("GANTZ"))).idFor("Gantz") shouldBe null
        linker(SeriesLinker.Found(1, listOf("Gantz")), SeriesLinker.Found(1, listOf("Gantz"))).idFor("Gantz") shouldBe 1L
    }

    @Test
    fun `nothing found and a folder name with no letters give null`(): Unit = runBlocking {
        linker().idFor("Frieren") shouldBe null
        var asked = false
        SeriesLinker { asked = true; emptyList() }.idFor("---") shouldBe null
        asked shouldBe false
    }
}
