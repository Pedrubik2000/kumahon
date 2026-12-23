package chimahon.anilist

import java.net.URI
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs

object OfficialPace {

    data class Found(val site: String, val cadence: Cadence?, val guessDay: Int?, val suggestedDays: Int? = null)

    private const val POCKET = "pocket.shonenmagazine.com"

    private const val MANGA_ONE = "Manga One"

    private const val DAYS = "月火水木金土日"

    private val sites = mapOf(
        "urasunday.com" to MANGA_ONE,
        "manga-one.com" to MANGA_ONE,
        POCKET to "Magazine Pocket",
        "www.sunday-webry.com" to "Sunday Webry",
        "comic-action.com" to "Web Action",
        "kuragebunch.com" to "Kurage Bunch",
    )

    private val japan = ZoneId.of("Asia/Tokyo")
    private val weekly = Regex("""最新話更新[：:]\s*毎週([$DAYS])曜""")
    private val mangaOneId = Regex("""^https://(?:urasunday\.com/title|manga-one\.com/manga)/(\d+)""")
    private val rhythm = Regex("""([毎隔])週([$DAYS])曜日更新""")
    private val next = Regex("""次回は (\d{1,2})/(\d{1,2}) \([$DAYS]\) に更新""")
    private val item = Regex("""<item>.*?</item>""", RegexOption.DOT_MATCHES_ALL)
    private val published = Regex("""<pubDate>([^<]+)</pubDate>""")

    private fun host(url: String) = runCatching { URI(url).takeIf { it.scheme == "https" }?.host }.getOrNull()

    private fun pages(links: List<String>) = links.distinct().filter { host(it) in sites }
        .sortedBy { if (host(it) == POCKET || sites[host(it)] == MANGA_ONE) 0 else 1 }

    fun pocket(html: String): Cadence? =
        weekly.find(html)?.let { Cadence(Speed.WEEKLY, DAYS.indexOf(it.groupValues[1]) + 1) }

    fun mangaOneOf(page: String): String? =
        mangaOneId.find(page)?.let { "https://manga-one.com/api/client?rq=title/list&title_ids=${it.groupValues[1]}" }

    fun mangaOne(answer: String, today: LocalDate): Cadence? {
        val (every, day) = rhythm.find(answer)?.destructured ?: return null
        val (month, date) = next.find(answer)?.destructured ?: return null
        val release = (-1L..1L).mapNotNull { runCatching { LocalDate.of(today.year + it.toInt(), month.toInt(), date.toInt()) }.getOrNull() }
            .minByOrNull { abs(ChronoUnit.DAYS.between(today, it)) } ?: return null
        val weekday = DAYS.indexOf(day) + 1
        return if (every == "毎") Cadence(Speed.WEEKLY, weekday) else Cadence(Speed.BIWEEKLY, weekday, release.toEpochDay())
    }

    fun feedOf(host: String, html: String): String? =
        Regex("""https://${Regex.escape(host)}/rss/series/\d+(?=["'\s<>]|$)""").find(html)?.value

    private val title = Regex("""<title>(.*?)</title>""", RegexOption.DOT_MATCHES_ALL)
    private val chapter = Regex("""^第?([0-9]+)話(?:$| [^\s\d(（【].*)""")
    private val other = Regex("""無料|再掲|再配信|再公開|復刻|前編|中編|後編|前半|後半|分割|番外|特別|おまけ|オマケ|告知|予告|[①-⑳]""")

    fun releases(rss: String): List<ChapterRelease> = item.findAll(rss).mapNotNull { block ->
        val raw = title.find(block.value)?.groupValues?.get(1)?.trim() ?: return@mapNotNull null
        if (other.containsMatchIn(raw)) return@mapNotNull null
        val name = java.text.Normalizer.normalize(raw.removeSurrounding("<![CDATA[", "]]>").trim(), java.text.Normalizer.Form.NFKC)
        val number = chapter.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
        val stamp = published.find(block.value)?.groupValues?.get(1)?.trim() ?: return@mapNotNull null
        val date = runCatching { ZonedDateTime.parse(stamp, DateTimeFormatter.RFC_1123_DATE_TIME) }.getOrNull()
            ?.withZoneSameInstant(japan)?.toLocalDate() ?: return@mapNotNull null
        ChapterRelease(number, date)
    }.toList()

    suspend fun find(links: List<String>, today: LocalDate, get: suspend (String) -> String): Found? {
        for (page in pages(links)) {
            readPage(page, today, get)?.let { return it }
        }
        return null
    }

    private suspend fun readPage(page: String, today: LocalDate, get: suspend (String) -> String): Found? {
        val host = host(page) ?: return null
        val site = sites.getValue(host)
        if (site == MANGA_ONE) return mangaOne(get(mangaOneOf(page) ?: return null), today)?.let { Found(site, it, it.day) }
        val html = get(page)
        if (host == POCKET) return pocket(html)?.let { Found(site, it, it.day) }
        val chapters = releases(get(feedOf(host, html) ?: return null))
        return PaceLogic.estimate(chapters, today)?.let { Found(site, null, null, it) }
    }
}
