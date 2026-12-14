package eu.kanade.tachiyomi.source.online.all

import org.jsoup.Jsoup
import org.jsoup.parser.Parser

object NyaaParser {
    data class Entry(val url: String, val title: String, val hash: String, val description: String)

    private val seedersText = Regex("""(\d+) seeders""")

    fun sizeAndSeeders(description: String): Pair<String?, Int?> =
        description.substringBefore(" · ").trim().takeIf { it.isNotEmpty() && it != "null" } to
            seedersText.find(description)?.groupValues?.get(1)?.toIntOrNull()

    fun parseRss(xml: String): List<Entry> =
        Jsoup.parse(xml, "", Parser.xmlParser()).select("item").mapNotNull { item ->
            val hash = item.selectFirst("nyaa|infoHash")?.text()?.lowercase() ?: return@mapNotNull null
            Entry(
                url = item.selectFirst("guid")?.text().orEmpty(),
                title = item.selectFirst("title")?.text().orEmpty(),
                hash = hash,
                description = "${item.selectFirst("nyaa|size")?.text()} · " +
                    "${item.selectFirst("nyaa|seeders")?.text()} seeders",
            )
        }
}
