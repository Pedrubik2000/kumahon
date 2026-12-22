package eu.kanade.tachiyomi.source.online.all

import eu.kanade.tachiyomi.source.model.FilterList
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import okhttp3.Headers
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.io.IOException

class KlmangaTest {
    @Test
    fun `only handle Klmanga chapter links`() = runBlocking {
        val source = Klmanga()
        val path = "/manga-raw/ダンダダン-raw-free/chapter-220/"
        source.getChapter("https://klmanga.hair$path?test=1")?.url shouldBe path
        source.getChapter("https://klmanga.hair.example.org$path") shouldBe null
        source.getChapter("https://klmanga.hair/manga-raw/d/") shouldBe null
        Unit
    }

    @Test
    fun `load the next batch with the previous markup`() = runBlocking {
        val first = "<img src='https://example.org/a'>"
        val pages = chapterImages { index, content ->
            if (index == 0) {
                content shouldBe ""
                """{"mes":"$first","going":1,"img_index":1,"next_timeout":1200}"""
            } else {
                index shouldBe 1
                content shouldBe first
                """{"mes":"<img src='https://example.org/b'>","going":"0","img_index":"2"}"""
            }
        }
        pages shouldBe listOf("https://example.org/a", "https://example.org/b")
        Unit
    }

    @Test
    fun `reject a truncated batch`() = runBlocking {
        val result = runCatching {
            chapterImages { _, _ ->
                """{"mes":"<img src='https://example.org/a'>","going":0,"img_index":2}"""
            }
        }
        (result.exceptionOrNull() is IOException) shouldBe true
        Unit
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "KLMANGA_LIVE", matches = "1")
    fun `stream Dandadan 220`() = runBlocking {
        val source = object : Klmanga() {
            override val client = OkHttpClient()
            override val headers = Headers.Builder().add("User-Agent", "Mozilla/5.0").build()
        }
        val series = source.getSearchManga(1, "ダンダダン", FilterList()).mangas.single { it.title == "ダンダダン" }
        val update = source.getMangaUpdate(series, emptyList(), true, true)
        update.manga.title shouldBe series.title
        val chapter = update.chapters.single { it.chapter_number == 220f }
        val link = source.getChapterUrl(chapter)
        source.getChapter(link)?.url shouldBe chapter.url
        source.getManga(link)?.url shouldBe series.url
        val pages = source.getPageList(chapter)
        pages.size shouldBe 19
        for (page in listOf(pages.first(), pages.last())) {
            source.getImage(page).use {
                val bytes = it.body.bytes()
                check(bytes.size > 1000 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte())
            }
        }
    }
}
