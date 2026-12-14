package chimahon.anilist

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.LocalDate

class ListFileAndVolumesTest {
    @Test fun listFileRoundTripsAndSurvivesBadOrMissingFiles(@TempDir dir: File) {
        val f = AniListListFile(File(dir, "anilist/list.json"))
        f.load() shouldBe SavedList()
        val list = listOf(AniListLibraryEntry(7, "CURRENT", progressVolumes = 3, native = "x", genres = listOf("Action")))
        f.save(99, list)
        f.save(100, list)
        f.load() shouldBe SavedList(100, list)
        File(dir, "anilist/list.json").writeText("{bad")
        f.load() shouldBe SavedList()
    }

    @Test fun lengthBucketsAreExclusive() {
        Length.SHORT.contains(5) shouldBe true
        Length.SHORT.contains(6) shouldBe false
        Length.MEDIUM.contains(5) shouldBe false
        Length.VERY_LONG.contains(31) shouldBe true
        Length.LONG.contains(null) shouldBe false
        Length.LONG.contains(0) shouldBe false
    }

    @Test fun volumesHereCountsNumbersInRange() {
        LocalVolumes.here(listOf(1.0, 2.0, 153.0), 18) shouldBe 2
        LocalVolumes.here(listOf(1.0, 2.0, 3.0, 5.0), 2, learned = true) shouldBe 3
        LocalVolumes.here(listOf(1.0, 2.0), null) shouldBe 2
    }

    @Test fun unreadCountsReadFlagsAndAniListProgress() {
        LocalVolumes.unread(listOf(1.0, 2.0, 3.0, -1.0), listOf(false, true, false, false), 1) shouldBe 2
    }

    @Test fun cadenceKeepsItsAnchorWhenNothingChanged() {
        val today = LocalDate.of(2026, 12, 13)
        val first = PaceLogic.cadenceFor(null, Speed.BIWEEKLY, 3, false, today)
        first.anchor shouldBe PaceLogic.anchorFor(today, 3)
        PaceLogic.cadenceFor(null, Speed.BIWEEKLY, 3, true, today).anchor shouldBe PaceLogic.anchorFor(today, 3) + 7
        PaceLogic.cadenceFor(first, Speed.BIWEEKLY, 3, true, today.plusDays(2)) shouldBe first
        PaceLogic.cadenceFor(first, Speed.WEEKLY, 3, false, today).anchor shouldBe first.anchor
    }
}
