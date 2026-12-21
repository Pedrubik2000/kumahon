package chimahon.anilist

import java.net.URI
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

object OfficialPace {

    data class Found(val site: String, val cadence: Cadence, val guessDay: Int?)

    private const val POCKET = "pocket.shonenmagazine.com"

    private val sites = mapOf(
        POCKET to "Magazine Pocket",
        "www.sunday-webry.com" to "Sunday Webry",
        "comic-action.com" to "Web Action",
        "kuragebunch.com" to "Kurage Bunch",
    )

    private val japan = ZoneId.of("Asia/Tokyo")
    private val weekly = Regex("""最新話更新[：:]\s*毎週([月火水木金土日])曜""")
    private val item = Regex("""<item>.*?</item>""", RegexOption.DOT_MATCHES_ALL)
    private val published = Regex("""<pubDate>([^<]+)</pubDate>""")

    private fun host(url: String) = runCatching { URI(url).takeIf { it.scheme == "https" }?.host }.getOrNull()

    fun pageOf(links: List<String>): String? = links.firstOrNull { host(it) in sites }

    fun pocket(html: String): Cadence? =
        weekly.find(html)?.let { Cadence(Speed.WEEKLY, "月火水木金土日".indexOf(it.groupValues[1]) + 1) }

    fun feedOf(host: String, html: String): String? = Regex("https://${Regex.escape(host)}/rss/series/\\d+").find(html)?.value

    fun dates(rss: String): List<LocalDate> = item.findAll(rss).mapNotNull { published.find(it.value) }.mapNotNull {
        runCatching { ZonedDateTime.parse(it.groupValues[1].trim(), DateTimeFormatter.RFC_1123_DATE_TIME) }.getOrNull()
            ?.withZoneSameInstant(japan)?.toLocalDate()
    }.toList()

    fun steady(dates: List<LocalDate>, today: LocalDate): Cadence? {
        val cadence = PaceLogic.fromDates(dates) ?: return null
        val (gap, silence) = when (cadence.speed) {
            Speed.WEEKLY -> 5L..9L to 28
            Speed.BIWEEKLY -> 10L..20L to 42
            Speed.MONTHLY -> 21L..45L to 90
        }
        val recent = dates.distinct().sortedDescending().take(16)
        val gaps = recent.zipWithNext { a, b -> ChronoUnit.DAYS.between(b, a) }
        return cadence.takeIf { gaps.count { it in gap } * 2 >= gaps.size && ChronoUnit.DAYS.between(recent.first(), today) <= silence }
    }

    suspend fun find(links: List<String>, today: LocalDate, get: suspend (String) -> String): Found? {
        val page = pageOf(links) ?: return null
        val host = host(page) ?: return null
        val site = sites.getValue(host)
        val html = get(page)
        if (host == POCKET) return pocket(html)?.let { Found(site, it, it.day) }
        val dates = dates(get(feedOf(host, html) ?: return null))
        return steady(dates, today)?.let { Found(site, it, PaceLogic.guessDay(dates)) }
    }
}
