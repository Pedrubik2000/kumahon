package eu.kanade.tachiyomi.source.online.all

import eu.kanade.tachiyomi.data.download.FileSize
import org.jsoup.Jsoup
import java.net.URLDecoder

object WpRawParser {
    data class Site(
        val baseUrl: String,

        val titleLink: String = "h2.entry-title a[href]",
        val cover: String = "img[src]",

        val oldestFirst: Boolean = false,
    )

    data class Post(val url: String, val title: String, val cover: String?)

    data class Volume(val label: String, val link: String, val mirrors: List<String> = emptyList(), val size: String? = null)
    data class Details(val title: String, val cover: String?, val volumes: List<Volume>)

    private val hosts = listOf(
        Regex("""(?:rapidgator\.net|rg\.to)/file/"""),
        Regex("""katfile\.[a-z]+/[a-z0-9]{8,}"""),
        Regex("""ex-load\.com/[a-z0-9]{8,}"""),
        Regex("""uploady\.io/[a-z0-9]{8,}"""),
        Regex("""ddownload\.com/[a-z0-9]{8,}"""),
        Regex("""ddl\.to/[a-z0-9]{8,}"""),

        Regex("""dailyuploads\.net/[a-z0-9]{8,}"""),
        Regex("""alfafile\.net/file/[a-z0-9]+"""),

        Regex("""sakurafile\.com/[a-z0-9]{8,}"""),
    )
    private val hosterLink = Regex("""^https?://(?:www\.)?([^/]+/[^?#]*)""", RegexOption.IGNORE_CASE)
    private val archive = Regex("""\.(?:rar|zip|7z|cbz|cbr|pdf|epub)$""", RegexOption.IGNORE_CASE)
    private val size = Regex("""\s*(?:[–\-]\s*[\d.]+\s*[KMG]i?B|\([^)]*\))\s*$""", RegexOption.IGNORE_CASE)

    private val alias = Regex("""\s*\[[^\]]*]$""")
    private val range = Regex(
        """\s*(?:(?:第\s*${VolumeLabels.ITEM}(?:${VolumeLabels.SEP}${VolumeLabels.ITEM})*|(?<!\d)${VolumeLabels.LIST})\s*巻[a-z]?\+?|全\s*\d+\s*巻|v(?:ol\.?)?\s*\d+(?:\s*-\s*\d+)?|\d+\s*-\s*\d+|0\d+|(?<=\s)${VolumeLabels.LIST})$""",
        RegexOption.IGNORE_CASE,
    )
    private val raw = Regex("""\s+raw$""", RegexOption.IGNORE_CASE)

    fun seriesTitle(title: String): String {
        val t = title.trim()
        val s = raw.replace(range.replace(raw.replace(alias.replace(t, "").ifBlank { t }, ""), ""), "").trim()
        return s.ifBlank { t }
    }

    fun parseList(site: Site, html: String): Pair<List<Post>, Boolean> {
        val doc = Jsoup.parse(html, site.baseUrl + "/")
        val posts = doc.select("article, div.post").mapNotNull { item ->
            val a = item.selectFirst(site.titleLink) ?: return@mapNotNull null
            Post(a.absUrl("href"), seriesTitle(a.text()), item.selectFirst(site.cover)?.absUrl("src"))
        }.distinctBy { it.url }

        val next = doc.selectFirst("a.next.page-numbers, a[rel=next], .nav-previous a[href], div.navigation a:matchesOwn(^›$)") != null
        return posts to next
    }

    fun parsePost(site: Site, html: String): Details {
        val doc = Jsoup.parse(html, site.baseUrl + "/")
        val title = doc.selectFirst("h1.entry-title")?.text()
            ?: doc.selectFirst("div.post-main h1 a")?.text()
            ?: doc.title().substringBefore(" | ")
        val body = doc.selectFirst("div.entry-content, div.post-main, div.posttext") ?: doc.body()
        val files = linkedMapOf<String, MutableList<Pair<Int, String>>>()
        val sizes = mutableMapOf<String, String>()
        body.select("a[href]").forEach { a ->
            val url = a.absUrl("href")
            val path = hosterLink.find(url)?.groupValues?.get(1) ?: return@forEach
            val rank = hosts.indexOfFirst { it.containsMatchIn(path.lowercase()) }.takeIf { it >= 0 } ?: return@forEach
            val file = fileName(url, a.text())
            files.getOrPut(file) { mutableListOf() } += rank to url
            FileSize.find(a.text())?.let { sizes.putIfAbsent(file, it) }
        }
        val volumes = files.map { (file, links) ->
            val sorted = links.sortedBy { it.first }.map { it.second }.distinct()
            Volume(archive.replace(file, ""), sorted.first(), sorted.drop(1), sizes[file])
        }
        return Details(
            seriesTitle(title),
            body.selectFirst("img[src]")?.absUrl("src"),
            if (site.oldestFirst) volumes.reversed() else volumes,
        )
    }

    private fun fileName(url: String, text: String): String {
        val segments = url.substringBefore('?').trimEnd('/').split('/')
        val last = runCatching { URLDecoder.decode(segments.last().replace("+", "%2B"), "UTF-8") }
            .getOrDefault(segments.last()).removeSuffix(".html")
        if (archive.containsMatchIn(last)) return last
        return size.replace(text.trim(), "").ifBlank { last }
    }
}
