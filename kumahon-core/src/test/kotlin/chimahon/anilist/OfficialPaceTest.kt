package chimahon.anilist

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.time.LocalDate

class OfficialPaceTest {

    private val today = LocalDate.of(2026, 12, 20)

    private fun saved(name: String) = javaClass.getResource("/pace/$name")!!.readText()

    private fun find(link: String, name: String, day: LocalDate = today, asked: MutableList<String> = mutableListOf()) = runBlocking {
        OfficialPace.find(listOf("https://twitter.com/x", link), day) { asked += it; saved(if ("/rss/" in it) "$name.rss" else "$name.html") }
    }

    @Test
    fun `Magazine Pocket states the weekday`() {
        val asked = mutableListOf<String>()
        find("https://pocket.shonenmagazine.com/episode/3269754496548746310", "pocket", asked = asked) shouldBe
            OfficialPace.Found("Magazine Pocket", Cadence(Speed.WEEKLY, 4), 4)
        asked.size shouldBe 1
    }

    @Test
    fun `Sunday Webry feed gives every 2 weeks on Friday in Japan`() {
        val asked = mutableListOf<String>()
        val found = find("https://www.sunday-webry.com/detail.php?title_id=5797", "webry", asked = asked)!!
        found shouldBe OfficialPace.Found("Sunday Webry", Cadence(Speed.BIWEEKLY, 5, LocalDate.of(2026, 12, 18).toEpochDay()), 5)
        asked shouldBe listOf("https://www.sunday-webry.com/detail.php?title_id=5797", "https://www.sunday-webry.com/rss/series/3269754496548915323")
    }

    @Test
    fun `Web Action feed gives monthly, a stopped series nothing`() {
        val found = find("https://comic-action.com/episode/13933686331665056851", "action-running")!!
        found.site shouldBe "Web Action"
        found.cadence.speed shouldBe Speed.MONTHLY
        (found.cadence.day in 1..9) shouldBe true
        found.guessDay shouldBe 5
        find("https://comic-action.com/episode/14079602755364921614", "action-stopped") shouldBe null
    }

    @Test
    fun `an irregular or silent series gives nothing`() {
        find("https://kuragebunch.com/episode/10834108156628844597", "kurage-paused") shouldBe null
        find("https://kuragebunch.com/episode/10834108156628844597", "kurage-paused", LocalDate.of(2026, 10, 24)) shouldBe null
        val webry = "https://www.sunday-webry.com/detail.php?title_id=5797"
        find(webry, "webry", LocalDate.of(2027, 1, 29))?.cadence?.speed shouldBe Speed.BIWEEKLY
        find(webry, "webry", LocalDate.of(2027, 1, 30)) shouldBe null
    }

    @Test
    fun `Manga One states every 2 weeks and the next date`() {
        val answers = saved("manga-one.txt").trim().split("\n\n")
        fun find(link: String, answer: String, asked: MutableList<String> = mutableListOf()) =
            runBlocking { OfficialPace.find(listOf(link), today) { asked += it; answer } }
        val asked = mutableListOf<String>()
        find("https://urasunday.com/title/2275", answers[0], asked) shouldBe
            OfficialPace.Found("Manga One", Cadence(Speed.BIWEEKLY, 1, LocalDate.of(2027, 1, 4).toEpochDay()), 1)
        find("https://urasunday.com/title/1927/174472", answers[1], asked)!!.cadence shouldBe
            Cadence(Speed.BIWEEKLY, 6, LocalDate.of(2026, 12, 26).toEpochDay())
        find("https://manga-one.com/manga/26821/chapter/286378", answers[2], asked)!!.cadence shouldBe
            Cadence(Speed.BIWEEKLY, 7, LocalDate.of(2027, 1, 3).toEpochDay())
        asked shouldBe listOf(2275, 1927, 26821).map { "https://manga-one.com/api/client?rq=title/list&title_ids=$it" }
    }

    @Test
    fun `Manga One weekly, and no speed without a rhythm or a next date`() {
        OfficialPace.mangaOne("毎週月曜日更新 最終更新 12/21 (月) 次回は 12/28 (月) に更新", today) shouldBe Cadence(Speed.WEEKLY, 1)
        listOf("隔週火曜日更新 最終更新 11/24 (火)", "毎週水曜日更新", "完結", "最終更新 11/30 (月) 次回は 12/30 (水) に更新", "隔週月曜日更新 次回は 13/40 (月) に更新", "")
            .forEach { OfficialPace.mangaOne(it, today) shouldBe null }
        listOf("https://manga-one.com/titles/rensai", "https://urasunday.com/").forEach { link ->
            runBlocking { OfficialPace.find(listOf(link), today) { error("read $it") } } shouldBe null
        }
    }

    @Test
    fun `other sites are never read`() {
        val links = listOf("https://comicride.jp/a", "https://takecomic.jp/series/1", "https://heros-web.com/episode/1", "http://comic-action.com/episode/1", "not a url", "https://comic-action.com.example.org/")
        OfficialPace.pageOf(links) shouldBe null
        runBlocking { OfficialPace.find(links, today) { error("read $it") } } shouldBe null
    }

    @Test
    fun `a changed page gives nothing and a failed read reaches the caller`() {
        listOf("https://pocket.shonenmagazine.com/episode/1", "https://comic-action.com/episode/1").forEach { link ->
            runBlocking { OfficialPace.find(listOf(link), today) { "<html></html>" } } shouldBe null
        }
        OfficialPace.dates("<item><pubDate>soon</pubDate></item><item></item>") shouldBe emptyList()
        assertThrows<IOException> { runBlocking { OfficialPace.find(listOf("https://comic-action.com/episode/1"), today) { throw IOException("HTTP 403") } } }
    }

    @Test
    fun `a title without a speed says ended, paused or cancelled when AniList says so`() {
        PaceLogic.unset("FINISHED", "Speed not found") shouldBe "Finished · Set it"
        PaceLogic.unset("HIATUS", "Speed not found") shouldBe "On hiatus · Set it"
        PaceLogic.unset("CANCELLED", "Not set") shouldBe "Cancelled · Set it"
        listOf("RELEASING", "NOT_YET_RELEASED", null).forEach { PaceLogic.unset(it, "Not set") shouldBe "Not set · Set it" }
    }
}
