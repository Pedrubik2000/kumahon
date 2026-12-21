package eu.kanade.tachiyomi.source.online.all

import eu.kanade.tachiyomi.data.coverage.CoverageMatch
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class VolumeLabelsTest {

    private fun fixture(name: String) = javaClass.getResource("/$name")!!.readText()

    private fun v(label: String) = VolumeLabels.volumes(label)

    @Test
    fun `labels the parsers make from the saved pages`() {
        // Excnn post: label lines; the archive name itself is a date
        ExcnnParser.parsePost(fixture("excnn/post.html")).volumes.map { v(it.label) } shouldBe listOf(
            setOf(1), setOf(2), setOf(1, 2), setOf(3), setOf(4, 5, 6),
        )
        v("excnn20-11-2026a07") shouldBe emptySet()

        // X3DL post: Uploady link text, a range with a second scan of part of it
        X3dlParser.parsePost(fixture("x3dl/post.html")).volumes.map { v(it.label) } shouldBe listOf(
            setOf(27), setOf(26), setOf(25), (22..24).toSet(), (15..21).toSet(), (1..14).toSet(),
        )
        v("Draft_King_27.rar (138.86 MB)") shouldBe setOf(27)
        v("[クロマツテツロウ] ドラフトキング 第01-27巻") shouldBe (1..27).toSet()

        // BsZip post: file names with a version letter
        WpRawParser.parsePost(WpRaw.BSZIP, fixture("wpraw/p16.html")).volumes.flatMap { v(it.label) }
            .containsAll(listOf(1, 2)) shouldBe true
        // A-Z Manga post: "_v01-02"
        WpRawParser.parsePost(WpRaw.A_ZMANGA, fixture("wpraw/p3.html")).volumes.flatMap { v(it.label) }
            .containsAll(listOf(1, 2)) shouldBe true
        // Manga Zone's Shonen Jump issues are year-issue, not volumes
        WpRawParser.parsePost(WpRaw.MANGA_ZONE, fixture("wpraw/p11.html")).volumes
            .filter { it.label.startsWith("Shonen_Jump_20") }
            .all { v(it.label).isEmpty() } shouldBe true

        // Nyaa: one torrent title each; every "第..巻" title gives volumes, magazines give none
        val titles = NyaaParser.parseRss(fixture("nyaa_rss.xml")).map { it.title }
        titles.filter { "巻" in it }.all { v(it).isNotEmpty() } shouldBe true
        titles.first { it.startsWith("DEAR BOYS ACT 4") }.let { v(it) } shouldBe (1..24).toSet()
        titles.first { it.startsWith("スタジオカバナ") }.let { v(it) } shouldBe (1..6).toSet()
        titles.first { it.startsWith("鋼の彼女と僕") }.let { v(it) } shouldBe setOf(1)
        titles.first { it.startsWith("二度目の恋は") }.let { v(it) } shouldBe setOf(2, 3)
        titles.filter { "号" in it || "No." in it }.all { v(it).isEmpty() } shouldBe true
    }

    @Test
    fun `a pack of chapters is told from a pack of volumes`() {
        VolumeLabels.areChapters(
            listOf(
                "DLRAW.TO_MASHLE - Raw Chapter 001/001.jpg",
                "DLRAW.TO_MASHLE - Raw Chapter 001/002.jpg",
                "DLRAW.TO_MASHLE - Raw Chapter 019/001.jpg",
                "DLRAW.TO_cover/000.jpg",
            ),
        ) shouldBe true
        VolumeLabels.areChapters(listOf("Title ch.12.zip", "Title ch.13.zip")) shouldBe true
        VolumeLabels.areChapters(listOf("タイトル 第19話/01.png")) shouldBe true
        VolumeLabels.areChapters(listOf("Masshuru v01-03s.rar", "Masshuru v04s.rar")) shouldBe false
        VolumeLabels.areChapters(listOf("MASHLE 第01巻/001.jpg", "MASHLE 第02巻/001.jpg")) shouldBe false
        VolumeLabels.areChapters(listOf("Chainsaw Man v01/001.jpg")) shouldBe false
        VolumeLabels.areChapters(emptyList()) shouldBe false
    }

    @Test
    fun `the s mark on a volume number`() {
        listOf("Masshuru_v01-03s", "Masshuru v04s.zip", "MASHLE_01s-05.rar", "13s-16s+", "20-21s", "Masshuru v17-18s.rar (342.5 MB)")
            .filter { !VolumeLabels.scans(it) } shouldBe emptyList()
        listOf("Masshuru v05", "01-02b", "06w-08w", "Draft_King_27.rar (138.86 MB)", "Vols 1-3", "第01-27巻")
            .filter { VolumeLabels.scans(it) } shouldBe emptyList()
    }

    @Test
    fun `shapes`() {
        v("04-06") shouldBe setOf(4, 5, 6)
        v("01-02b") shouldBe setOf(1, 2)
        v("03") shouldBe setOf(3)
        v("第01-27巻") shouldBe (1..27).toSet()
        v("Shiawasekanakonokoroshiyaseikatsu_01x+09") shouldBe setOf(1, 9)
        v("Shiawasekanakonokoroshiyaseikatsu_01x+09.rar – 90.72 MB") shouldBe setOf(1, 9)
        v("幸せカナコの殺し屋生活 raw 第01、09巻") shouldBe setOf(1, 9)
        v("第01-03、05巻") shouldBe setOf(1, 2, 3, 5)
        v("[泉朝樹] 見える子ちゃん 第01-15巻+") shouldBe (1..15).toSet()
        v("01+02") shouldBe setOf(1, 2)
        v("Title+") shouldBe emptySet()
        v("[松田あお] 地下アイドルを影で支える俺 全03巻") shouldBe setOf(1, 2, 3)
        v("全３巻") shouldBe setOf(1, 2, 3)
        v("Vol. 12") shouldBe setOf(12)
        v("v12") shouldBe setOf(12)
        v("第12巻") shouldBe setOf(12)
        v("保健室の鍵閉めてっ_v01-02") shouldBe setOf(1, 2)
        v("Kaguharasan_no_fetish_02w") shouldBe setOf(2)
        v("15-21 20-21s") shouldBe (15..21).toSet()
        v("MASHLE_01s-05") shouldBe (1..5).toSet()
        v("MASHLE_06w-08w") shouldBe setOf(6, 7, 8)
        v("MASHLE_13s-16s+") shouldBe (13..16).toSet()
        v("Isekaisikuojisan_01b-08") shouldBe (1..8).toSet()
        v("01-14 01-04別スキャン") shouldBe (1..14).toSet()
        v("Shonen_Jump_2026-04-05") shouldBe emptySet()
        v("2024") shouldBe emptySet()
        v("(138.86 MB)") shouldBe emptySet()
        v("Daimajin Kanon | 大魔神カノン") shouldBe emptySet()
        v("[Hatakeyama_Tohya]_Koyoi,_Hitozuma_no_Yawahada_no_Naka_de") shouldBe emptySet()
    }

    private fun strays(vararg labels: String) = VolumeLabels.dropStrays(labels.toList()) { it }

    @Test
    fun `a file of another series in a post is dropped`() {
        val tengoku = (1..13).map { "Tengoku_Daimakyou_v%02d.rar".format(it) } + "Tengoku_Daimakyou_v14.rar – 120 MB"
        val kept = VolumeLabels.dropStrays(tengoku + "Fragile_Byourii_v30.rar – 79.6 MB") { it }
        kept shouldBe tengoku
        kept.flatMap { v(it) }.max() shouldBe 14
    }

    @Test
    fun `another spelling of the title or a next volume is never dropped`() {
        val tengoku = (1..10).map { "Tengoku_Daimakyou_v%02d.rar".format(it) }
        val titles = listOf("Heavenly Delusion", "Tengoku Daimakyou")
        val isTitle = { s: String -> CoverageMatch.matches(titles, s) }
        val heavenly = tengoku + (11..14).map { "Heavenly_Delusion_v$it.rar" }
        VolumeLabels.dropStrays(heavenly, isTitle) { it } shouldBe heavenly
        val shoujo = (1..5).map { "Shoujo_v0$it.rar" } + "Shojo_v06.rar"
        VolumeLabels.dropStrays(shoujo, { false }) { it } shouldBe shoujo
        val jjk = tengoku + (11..14).map { "JJK_v$it.rar" }
        VolumeLabels.dropStrays(jjk, { false }) { it } shouldBe jjk
        VolumeLabels.dropStrays(tengoku + "Fragile_Byourii_v30.rar", isTitle) { it } shouldBe tengoku
        VolumeLabels.dropStrays(tengoku + "Fragile_Byourii.rar", isTitle) { it } shouldBe tengoku + "Fragile_Byourii.rar"
    }

    @Test
    fun `nothing is dropped without a clear majority or a stem`() {
        strays("Fragile_Byourii_v30.rar").size shouldBe 1
        strays("Tengoku_v01", "Fragile_v02").size shouldBe 2
        strays("第01巻.rar", "01.zip", "02.zip", "Vol 03.rar").size shouldBe 4
        strays("Title_v01", "Title_v02", "Title_v03", "").size shouldBe 4
    }

    @Test
    fun `a Japanese and a romaji stem in one post both stay`() {
        val labels = listOf("Tengoku_Daimakyou_v01", "Tengoku_Daimakyou_v02", "Tengoku_Daimakyou_v03", "天国大魔境 第04巻")
        VolumeLabels.dropStrays(labels) { it } shouldBe labels
        val spelled = listOf("Tengoku_Daimakyou_v01", "Tengoku_Daimakyou_v02", "Tengoku_Daimakyo_v03", "Tengoku_Daimakyo_v04", "Tengoku_Daimakyou_v05")
        VolumeLabels.dropStrays(spelled) { it } shouldBe spelled
    }

    @Test
    fun `the saved posts lose nothing`() {
        val wp = mapOf(11 to WpRaw.MANGA_ZONE, 16 to WpRaw.BSZIP, 9 to WpRaw.RAWXT, 3 to WpRaw.A_ZMANGA, 4 to WpRaw.MANGA_ZIP)
        val labels = wp.map { (n, site) -> WpRawParser.parsePost(site, fixture("wpraw/p$n.html")).volumes.map { it.label } } +
            listOf(ExcnnParser.parsePost(fixture("excnn/post.html")).volumes.map { it.label }) +
            listOf("post.html", "post2.html", "post3.html").map { X3dlParser.parsePost(fixture("x3dl/$it")).volumes.map { v -> v.label } }
        labels.sumOf { it.size } shouldBe labels.sumOf { VolumeLabels.dropStrays(it) { l -> l }.size }
        (labels.sumOf { it.size } > 20) shouldBe true
    }
}
