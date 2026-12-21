package eu.kanade.tachiyomi.source.online.all

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class WpRawParserTest {

    private fun fixture(name: String) = javaClass.getResource("/wpraw/$name")!!.readText()

    private val allowed = Regex(
        """^https?://(?:www\.)?(rapidgator\.net|rg\.to|katfile\.[a-z]+|ex-load\.com|uploady\.io|ddownload\.com|ddl\.to|sakurafile\.com)/""",
    )

    // fixture number -> site, least volumes its post fixture must give
    private val sites = listOf(
        Triple(11, WpRaw.MANGA_ZONE, 1),
        Triple(16, WpRaw.BSZIP, 1),
        Triple(9, WpRaw.RAWXT, 1),
        Triple(3, WpRaw.A_ZMANGA, 1),
        Triple(4, WpRaw.MANGA_ZIP, 14),
    )

    @Test
    fun `list, page 2, search and post of each blog`() {
        sites.forEach { (n, site, minVolumes) ->
            val (posts, hasNext) = WpRawParser.parseList(site, fixture("s$n.html"))
            (posts.isNotEmpty() && hasNext) shouldBe true
            posts.all { it.title.isNotBlank() && it.url.startsWith("http") } shouldBe true
            WpRawParser.parseList(site, fixture("pg$n.html")).second shouldBe true
            val (found, _) = WpRawParser.parseList(site, fixture("q$n.html"))
            val post = WpRawParser.parsePost(site, fixture("p$n.html"))
            (post.volumes.size >= minVolumes) shouldBe true
            post.volumes.all { allowed.containsMatchIn(it.link) } shouldBe true
            post.volumes.map { it.label }.distinct().size shouldBe post.volumes.size
            println(
                "${site.baseUrl}: list ${posts.size} (first '${posts.first().title}'), search ${found.size}" +
                    found.joinToString(prefix = " [", postfix = "]") { it.title } +
                    ", post '${post.title}' ${post.volumes.size} volumes: " +
                    post.volumes.take(8).joinToString { "${it.label} = ${it.link.substringAfter("://").substringBefore('/')}" },
            )
        }
        WpRawParser.seriesTitle("ドラフトキング raw 第01-27巻 [Dorafuto Kingu vol 01-27]") shouldBe "ドラフトキング"
        WpRawParser.seriesTitle("[松田あき] 地下アイドルを影で支える俺 全03巻") shouldBe "[松田あき] 地下アイドルを影で支える俺"
        WpRawParser.seriesTitle("Title v01-05") shouldBe "Title"
        val zip = WpRawParser.parsePost(WpRaw.MANGA_ZIP, fixture("p4.html"))
        zip.title shouldBe "マッシュル-MASHLE-"
        zip.volumes.first().label shouldBe "Masshuru_v01-03s"
        VolumeLabels.volumes(zip.volumes.first().label) shouldBe setOf(1, 2, 3)
        WpRawParser.seriesTitle("[author] Title 01-05") shouldBe "[author] Title"
    }

    @Test
    fun `a list of volumes is cut from the title, digits of the title stay`() {
        val kanako = listOf("幸せカナコの殺し屋生活", "Shiawase Kanako no Koroshiya Seikatsu", "Happy Kanako's Killer Life")
        val zone = "幸せカナコの殺し屋生活 raw 第01、09巻 [Shiawase kanako no koroshiya seikatsu vol 01、09]"
        val bszip = "[若林稔弥] 幸せカナコの殺し屋生活 第01x+09巻"
        WpRawParser.seriesTitle(zone) shouldBe "幸せカナコの殺し屋生活"
        WpRawParser.seriesTitle(bszip) shouldBe "[若林稔弥] 幸せカナコの殺し屋生活"
        eu.kanade.tachiyomi.data.coverage.CoverageMatch.matches(kanako, WpRawParser.seriesTitle(zone)) shouldBe true
        eu.kanade.tachiyomi.data.coverage.CoverageMatch.matches(kanako, WpRawParser.seriesTitle(bszip)) shouldBe true
        eu.kanade.tachiyomi.data.coverage.CoverageMatch.matches(kanako, "[若林稔弥] 幸せカナコの殺し屋生活") shouldBe true
        eu.kanade.tachiyomi.data.coverage.CoverageMatch.matches(kanako, "[若林稔弥] ぱちん娘。") shouldBe false
        WpRawParser.seriesTitle("[泉朝樹] 見える子ちゃん 第01-15巻+") shouldBe "[泉朝樹] 見える子ちゃん"
        WpRawParser.seriesTitle("[ケンイチ×アマセケイ] 黒のジーク 第01巻s") shouldBe "[ケンイチ×アマセケイ] 黒のジーク"
        WpRawParser.seriesTitle("Title 第01・03・05巻") shouldBe "Title"
        WpRawParser.seriesTitle("Title 01, 09") shouldBe "Title"
        WpRawParser.seriesTitle("Title 01&02") shouldBe "Title"
        WpRawParser.seriesTitle("[sheepD] 百合営業ですが、なにか2") shouldBe "[sheepD] 百合営業ですが、なにか2"
        WpRawParser.seriesTitle("[天海杏菜] ガチ恋カウント2.9 第01-02巻") shouldBe "[天海杏菜] ガチ恋カウント2.9"
        WpRawParser.seriesTitle("[衛藤ヒロユキ] 魔法陣グルグル2 第01-20巻") shouldBe "[衛藤ヒロユキ] 魔法陣グルグル2"
        WpRawParser.seriesTitle("DEAR BOYS ACT 4") shouldBe "DEAR BOYS ACT 4"
        WpRawParser.seriesTitle("ヤングガンガン 2026年 No.22") shouldBe "ヤングガンガン 2026年 No.22"
        WpRawParser.seriesTitle("[Chinozo×三月みどり] x3") shouldBe "[Chinozo×三月みどり] x3"
        ExcnnParser.seriesTitle("Title 01+09") shouldBe "Title"
        ExcnnParser.seriesTitle("Title 01-05") shouldBe "Title"
        ExcnnParser.seriesTitle("Title2") shouldBe "Title2"
        X3dlParser.seriesTitle("幸せカナコの殺し屋生活 第01、09巻") shouldBe "幸せカナコの殺し屋生活"
        X3dlParser.seriesTitle("ドラフトキング 第01-27巻") shouldBe "ドラフトキング"
    }

    @Test
    fun `a volume carries the size its link text says`() {
        val html = """<html><body><div class="entry-content"><h1 class="entry-title">T v01-02</h1>
            <a href="https://katfile.com/abcdefgh12/T_01.rar.html">T_01.rar - 138 MB</a>
            <a href="https://rapidgator.net/file/abc/T_01.rar.html">T_01.rar</a>
            <a href="https://katfile.com/zyxwvuts98/T_02.rar.html">T_02.rar</a></div></body></html>"""
        WpRawParser.parsePost(WpRaw.MANGA_ZONE, html).volumes.map { it.label to it.size } shouldBe
            listOf("T_02" to null, "T_01" to "138 MB") // oldestFirst site: reversed
    }
}
