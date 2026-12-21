package eu.kanade.tachiyomi.source.online.all

import org.jsoup.Jsoup

object ExcnnParser {
    const val BASE = "https://excnn.com"

    data class Post(val url: String, val title: String, val cover: String?)

    data class Volume(val label: String, val link: String, val mirrors: List<String> = emptyList())

    data class Details(val title: String, val cover: String?, val volumes: List<Volume>)

    private val postUrl = Regex("""^https?://(?:www\.)?excnn\.com/manga-raw/\d+-[^/]*\.html$""")

    private val range = Regex("""\s+${VolumeLabels.ITEM}(?:${VolumeLabels.SEP}${VolumeLabels.ITEM})*$""", RegexOption.IGNORE_CASE)

    private val labelLine = Regex("""(\S+)\s*=\s*([\w.-]+)$""")

    private val archive = Regex("""/([^/]+\.(?:rar|zip|7z|cbz|cbr|cb7|pdf|epub))(?:\.html)?$""", RegexOption.IGNORE_CASE)

    fun isPost(url: String) = postUrl.matches(url.trim())

    fun seriesTitle(title: String) = range.replace(title.trim(), "").ifBlank { title.trim() }

    fun parseList(html: String): Pair<List<Post>, Boolean> {
        val doc = Jsoup.parse(html, BASE)
        val posts = doc.select("div.base").mapNotNull { base ->
            val a = base.selectFirst(".heading a[href]") ?: return@mapNotNull null
            val url = a.absUrl("href")
            if (!isPost(url)) return@mapNotNull null
            val cover = base.selectFirst("div.maincont img[src], div.short-story img[src]")?.absUrl("src")
            Post(url, seriesTitle(a.text()), cover)
        }.distinctBy { it.url }
        return posts to (doc.selectFirst("span.nnext a") != null)
    }

    fun parsePost(html: String): Details {
        val doc = Jsoup.parse(html, BASE)
        val body = doc.selectFirst("div.maincont") ?: error("No post body")
        val labels = body.select("p").mapNotNull { labelLine.find(it.ownText().trim()) }
            .associate { it.groupValues[2] to it.groupValues[1] }
        val volumes = body.select("a[href]").map { it.absUrl("href") }
            .mapNotNull { url -> archive.find(url)?.let { it.groupValues[1] to url } }
            .groupBy({ it.first }, { it.second })
            .map { (file, urls) ->

                val link = urls.firstOrNull { "rapidgator." in it } ?: urls.first()
                Volume(labels[file.substringBeforeLast('.')] ?: file, link, urls.distinct() - link)
            }
        val title = doc.selectFirst("h1.heading")?.text().orEmpty()
        return Details(seriesTitle(title), body.selectFirst("img[src]")?.absUrl("src"), volumes)
    }
}
