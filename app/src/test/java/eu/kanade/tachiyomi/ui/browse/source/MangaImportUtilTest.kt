package eu.kanade.tachiyomi.ui.browse.source

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class MangaImportUtilTest {

    @Test
    fun `separate downloads of one series get one name`() {
        val names = listOf(
            "[Group] Yotsuba&! v01-03 (Digital).rar",
            "Yotsuba&! v03-05.rar",
            "Yotsuba&! Vol. 06-09 (2020).zip",
            "Yotsuba&! 2.cbz",
            "Yotsuba&! 2w.cbz",
            "Yotsuba&! 01-03",
            "Yotsuba&!_v10",
            "Yotsuba&! 01-09w6.rar",
            "Yotsuba&! 10w.rar",
        )
        names.map { MangaImportUtil.seriesTitle(it) }.distinct() shouldBe listOf("Yotsuba&!")
    }

    @Test
    fun `keeps dots and numbers that belong to the title`() {
        MangaImportUtil.seriesTitle("Dr. Stone v01.cbz") shouldBe "Dr. Stone"
        MangaImportUtil.seriesTitle("Mob Psycho 100 v01-03.rar") shouldBe "Mob Psycho 100"
        MangaImportUtil.seriesTitle("よつばと! 第01巻.zip") shouldBe "よつばと!"
    }

    @Test
    fun `volume names`() {
        MangaImportUtil.volumeName("[十五夜] バツイチで泣き虫なおとなりさん 第02巻s.zip") shouldBe "第02巻 s"
        MangaImportUtil.volumeName("よつばと! 第1巻.cbz") shouldBe "第01巻"
        MangaImportUtil.volumeName("[Group] Yotsuba&! v03 (Digital).cbz") shouldBe "Vol. 03"
        MangaImportUtil.volumeName("Yotsuba&! Vol. 12.cbz") shouldBe "Vol. 12"
        MangaImportUtil.volumeName("Yotsuba&! 2w.cbz") shouldBe "Vol. 02 w"
        MangaImportUtil.volumeName("Mob Psycho 100 v01.cbz") shouldBe "Vol. 01"
        // a page size after the number is not the volume (the tablet got a "第1200巻", 2026-11-28)
        MangaImportUtil.volumeName("Maoujou de Oyasumi_01_1200") shouldBe "Vol. 01"
        MangaImportUtil.volumeName("01_1200") shouldBe "Vol. 01"
        MangaImportUtil.volumeName("Title 2019") shouldBe "Title 2019"
        // the tablet's folder: "魔王城でおやすみ 第06巻" in Shift-JIS, read as code page 437
        MangaImportUtil.volumeName("ûéëñÅTé+é¿éGé+é¦ æµ06è¬") shouldBe "第06巻"
        MangaImportUtil.volumeName("Extras (Digital).cbz") shouldBe "Extras"
    }

    @Test
    fun `key ignores case and punctuation`() {
        MangaImportUtil.seriesKey("Dr. Stone") shouldBe MangaImportUtil.seriesKey("dr stone")
        MangaImportUtil.seriesKey("Tada de wa Dakaremasen") shouldBe
            MangaImportUtil.seriesKey(MangaImportUtil.seriesTitle("Tadade wa daka remasen 01-09w6"))
    }

    @Test
    fun `trailing underscore after a range`() {
        listOf("Ao_no_Hako_01b-10.rar", "Ao_no_Hako_11-19_.rar", "Ao_no_Hako_27.rar")
            .map { MangaImportUtil.seriesTitle(it) }.distinct() shouldBe listOf("Ao no Hako")
    }
}
