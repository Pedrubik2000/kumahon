package eu.kanade.tachiyomi.source.online.all

import org.jsoup.Jsoup
import java.net.URI

object KlmangaParser {
    const val origin = "https://klmanga.hair"
    private val chapterPath = Regex("""chapter-(\d+(?:[.-]\d+)?)/?""")
    private val readingId = Regex("""\breading_chapter\s*:\s*(\d+)""")

    data class Series(val title: String, val url: String)
    data class Chapter(val number: String, val url: String)

    fun search(html: String) = Jsoup.parse(html, origin).select("h2.name a[href], a.thumb[title][href]").mapNotNull {
        val url = it.absUrl("href")
        val title = it.text().ifBlank { it.attr("title") }.substringBefore(" (Raw").trim()
        if (title.isNotEmpty() && url.startsWith("$origin/manga-raw/")) Series(title, url) else null
    }.distinctBy { it.url }

    fun chapters(html: String, series: Series): List<Chapter> {
        val prefix = series.url.trimEnd('/') + "/"
        return Jsoup.parse(html, origin).select("h4 a[href]").mapNotNull {
            val url = it.absUrl("href")
            if (!url.startsWith(prefix, ignoreCase = true)) return@mapNotNull null
            val match = chapterPath.matchEntire(url.substring(prefix.length)) ?: return@mapNotNull null
            Chapter(match.groupValues[1].replace('-', '.'), url)
        }.distinctBy { it.number }
    }

    fun readingChapter(html: String) = readingId.find(html)?.groupValues?.get(1)

    fun pages(fragment: String) = Jsoup.parseBodyFragment(fragment).select("img[src]").mapNotNull {
        val url = it.attr("src").trim()
        val uri = runCatching { URI(url) }.getOrNull()
        url.takeIf { uri?.scheme == "https" && uri.host != null && uri.userInfo == null }
    }
}
