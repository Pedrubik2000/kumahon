package tachiyomi.domain.chapter.service

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ChapterRecognitionSharedTest {
    private val names = listOf(
        Triple("地縛少年 花子くん", "第01巻", 1.0),
        Triple("地縛少年 花子くん", "第12巻", 12.0),
        Triple("Frieren", "Vol. 03", 3.0),
        Triple("Frieren", "Vol. 02 b", 2.0),
        Triple("Mokushiroku Alice", "Mokushiroku Alice Vol.1 Ch.4: Misrepresentation", 4.0),
        Triple("X", "X 7.5", 7.5),
        Triple("Series", "Series 3a", 3.0 + 0.1),
        Triple("Series", "Series 3 extra", 3.0 + 0.99),
        Triple("Series", "Series 3 omake", 3.0 + 0.98),
        Triple("Series", "Series 4 special", 4.0 + 0.97),
        Triple("Series", "Series Vol.2 Ch.15", 15.0),
        Triple("Series", "Series v05", 5.0),
        Triple("Series", "Cover", -1.0),
        Triple("Series", "[Group] Series 第08巻 (Digital)", 8.0),
        Triple("Bleach", "Bleach 567: Down With Snowwhite", 567.0),
        Triple("Prison School", "Prison School 12 v.1 vol004 version1243 volume64", 12.0),
        Triple("Series", "Series 10-5", 10.5),
        Triple("Series", "Series 第100巻", 100.0),
        Triple("Series", "Series Chapter 2.1", 2.0 + 0.1),
        Triple("Series", "第03巻 w", 3.0),
    )

    @Test fun androidAndTheSharedCopyReadTheSameNames(): Unit {
        names.size shouldBe 20
        for ((title, name, expected) in names) {
            ChapterRecognition.parseChapterNumber(title, name) shouldBe expected
            chimahon.volume.ChapterRecognition.parseChapterNumber(title, name) shouldBe expected
        }
    }
}
