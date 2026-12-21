package eu.kanade.tachiyomi.source.online.all

import eu.kanade.tachiyomi.data.download.FileSize
import org.jsoup.Jsoup
import java.util.Base64

object X3dlParser {
    const val BASE = "https://x3dl.net"

    data class Post(val url: String, val title: String, val cover: String?)

    data class Volume(val label: String, val link: String, val mirrors: List<String> = emptyList(), val size: String? = null)

    data class Details(val title: String, val cover: String?, val volumes: List<Volume>)

    private val range = Regex("""\s*(?:第\s*${VolumeLabels.ITEM}(?:${VolumeLabels.SEP}${VolumeLabels.ITEM})*|(?<!\d)${VolumeLabels.LIST}|全\s*\d+)\s*巻$""", RegexOption.IGNORE_CASE)

    private val labelLine = Regex("""^第\s*([\d\s-]+?)\s*巻\s*(.*)$""")
    private val size = Regex("""\s*\([^)]*\)$""")

    fun seriesTitle(title: String) = range.replace(title.trim(), "").ifBlank { title.trim() }

    fun parseList(html: String): Pair<List<Post>, Boolean> {
        val doc = Jsoup.parse(html, "$BASE/wp/")
        val posts = doc.select("article.mh-loop-item").mapNotNull { item ->
            val a = item.selectFirst("h3.entry-title a[href]") ?: return@mapNotNull null

            Post(a.absUrl("href"), seriesTitle(a.text()), item.selectFirst("figure.mh-loop-thumb img[src]")?.absUrl("src"))
        }
        return posts to (doc.selectFirst("a.next.page-numbers") != null)
    }

    fun parsePost(html: String): Details {
        val doc = Jsoup.parse(html, "$BASE/wp/")
        val title = doc.selectFirst("h1.entry-title")?.text()
            ?: doc.title().substringBefore(" | ")
        val content = doc.selectFirst("div.entry-content") ?: doc.body()
        var label: String? = null

        val found = linkedMapOf<Pair<String?, String>, MutableList<String>>()
        val sizes = mutableMapOf<Pair<String?, String>, String>()
        content.select("p, a[href*=link.x3dl.net/wp/link/n?url=], a[href*=/wp/zip/wp-ads3?url=]").forEach { el ->
            if (el.tagName() == "p") {
                labelLine.find(el.text().trim())?.let { label = "${it.groupValues[1]} ${it.groupValues[2]}".trim() }
                return@forEach
            }
            val value = el.attr("href").substringAfter("url=")
            val link = if ("wp-ads3" in el.attr("href")) {
                rapidGator(value)
            } else {
                base64(value)?.let(::String)?.takeIf { it.startsWith("https://") }
            } ?: return@forEach
            val file = size.replace(el.text().trim(), "").ifBlank { link.trimEnd('/').substringAfterLast('/') }
            found.getOrPut(label to file) { mutableListOf() } += link
            FileSize.find(el.text())?.let { sizes.putIfAbsent(label to file, it) }
        }
        val kept = found.mapNotNull { (key, links) ->
            val main = links.firstOrNull { it.startsWith("https://uploady.io/") }
                ?: links.firstOrNull { rapidGatorLink.containsMatchIn(it) }
                ?: return@mapNotNull null
            key to listOf(main) + (links.distinct() - main)
        }
        val perLabel = kept.groupingBy { it.first.first }.eachCount()
        val volumes = kept.map { (key, links) ->
            val (label, file) = key
            val name = when {
                label == null -> file
                perLabel.getValue(label) > 1 -> "$label $file"
                else -> label
            }
            Volume(name, links.first(), links.drop(1), sizes[key])
        }
        val cover = content.selectFirst("figure.entry-thumbnail img[src]")?.absUrl("src")
        return Details(seriesTitle(title), cover, volumes)
    }

    private val rapidGatorLink = Regex("""^https://(rg\.to|rapidgator\.net)/file/[0-9a-f]{32}""")

    private val key = "f91f4d061c663e30e058cb62bd7e4ec5".toByteArray()

    fun rapidGator(value: String): String? {
        val c = base64(value) ?: return null
        val plain = String(ByteArray(c.size) { i -> (c[i] - key[i % key.size]).toByte() }, Charsets.ISO_8859_1)
        return rapidGatorLink.find(plain)?.value
    }

    private fun base64(value: String) = runCatching {
        Base64.getDecoder().decode(java.net.URLDecoder.decode(value, "UTF-8").replace('-', '+').replace('_', '/'))
    }.getOrNull()
}
