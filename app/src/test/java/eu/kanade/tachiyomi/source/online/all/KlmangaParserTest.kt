package eu.kanade.tachiyomi.source.online.all

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class KlmangaParserTest {
    @Test
    fun `follow the selected Japanese series only`() {
        val series = KlmangaParser.search(
            """<h2 class="name"><a href="/manga-raw/d/">ダンダダン (Raw – Free)</a></h2>""",
        ).single()
        series.title shouldBe "ダンダダン"
        KlmangaParser.chapters(
            """<h4><a href="/manga-raw/d/chapter-220/">220</a>
                <a href="/manga-raw/other/chapter-1/">1</a>
                <a href="/manga-raw/d/chapter-219-5/">extra</a></h4>""",
            series,
        ).map { it.number } shouldBe listOf("220", "219.5")
    }

    @Test
    fun `use the reading id and keep image order including repeated pages`() {
        KlmangaParser.readingChapter("post: 42, reading_chapter: 829672,") shouldBe "829672"
        KlmangaParser.readingChapter("post: 42") shouldBe null
        val a = "https://example.org:183/d/a"
        val b = "https://example.org/d/b"
        KlmangaParser.pages(
            """<img src="$a"><img src='data:bad'><img src='$b'><img src='$a'>""",
        ) shouldBe listOf(a, b, a)
    }
}
