package chimahon.anilist

import chimahon.anilist.VolumeCountsLogic.Known
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class VolumeCountsLogicTest {

    private val day = 24 * 60 * 60 * 1000L

    @Test
    fun `merge keeps the highest count and never erases one`() {
        VolumeCountsLogic.merge(null, 8, "coverage", 1) shouldBe Known(8, "coverage", 1)
        VolumeCountsLogic.merge(Known(8, "coverage", 1), 5, "mangadex", 2) shouldBe Known(8, "coverage", 1)
        VolumeCountsLogic.merge(Known(8, "coverage", 1), 9, "mangadex", 2) shouldBe Known(9, "mangadex", 2)
        VolumeCountsLogic.merge(Known(8, "coverage", 1), null, "mangadex", 2) shouldBe Known(8, "coverage", 1)

        VolumeCountsLogic.merge(null, null, "mangadex", 2) shouldBe Known(null, "mangadex", 2)
        VolumeCountsLogic.merge(Known(null, "mangadex", 1), 0, "mangadex", 3) shouldBe Known(null, "mangadex", 3)
        VolumeCountsLogic.merge(Known(null, "mangadex", 1), 4, "coverage", 3) shouldBe Known(4, "coverage", 3)
    }

    @Test
    fun `asked again only when nothing was found 30 days ago`() {
        val now = 100 * day
        VolumeCountsLogic.shouldAsk(null, now) shouldBe true
        VolumeCountsLogic.shouldAsk(Known(12, "mangadex", 0), now) shouldBe false
        VolumeCountsLogic.shouldAsk(Known(null, "mangadex", now - 29 * day), now) shouldBe false
        VolumeCountsLogic.shouldAsk(Known(null, "mangadex", now - 30 * day), now) shouldBe true
    }

    @Test
    fun `merge keeps the MangaUpdates fields`() {
        VolumeCountsLogic.merge(Known(8, "mangaupdates", 1, mu = 8, muAt = 1), 9, "coverage", 2) shouldBe
            Known(9, "coverage", 2, mu = 8, muAt = 1)
    }

    @Test
    fun `MangaUpdates wins over MangaDex both ways but not over higher coverage`() {
        val mu = 13
        VolumeCountsLogic.withMangaUpdates(Known(20, "mangadex", 1), mu, false, null, 5) shouldBe
            Known(13, "mangaupdates", 5, mu = 13, muAt = 5)
        VolumeCountsLogic.withMangaUpdates(Known(9, "mangadex", 1), mu, false, null, 5) shouldBe
            Known(13, "mangaupdates", 5, mu = 13, muAt = 5)
        VolumeCountsLogic.withMangaUpdates(null, mu, false, null, 5) shouldBe Known(13, "mangaupdates", 5, mu = 13, muAt = 5)

        VolumeCountsLogic.withMangaUpdates(Known(20, "mangadex", 1), mu, false, 14, 5) shouldBe
            Known(14, "coverage", 5, mu = 13, muAt = 5)
        VolumeCountsLogic.withMangaUpdates(Known(15, "coverage", 1), mu, false, null, 5) shouldBe
            Known(15, "coverage", 5, mu = 13, muAt = 5)
        VolumeCountsLogic.withMangaUpdates(Known(10, "coverage", 1), mu, false, 12, 5) shouldBe
            Known(13, "mangaupdates", 5, mu = 13, muAt = 5)

        VolumeCountsLogic.withMangaUpdates(Known(9, "mangadex", 1), null, false, null, 5) shouldBe Known(9, "mangadex", 1, muAt = 5)
        VolumeCountsLogic.withMangaUpdates(null, null, true, null, 5) shouldBe
            Known(muAt = 5, muDone = true)
        VolumeCountsLogic.withMangaUpdates(Known(12, "mangaupdates", 1, mu = 12, muAt = 1), null, false, null, 5) shouldBe
            Known(12, "mangaupdates", 1, mu = 12, muAt = 5)
    }

    @Test
    fun `MangaUpdates re-ask rules`() {
        val now = 100 * day
        VolumeCountsLogic.askMangaUpdates(null, releasing = true, now) shouldBe true

        VolumeCountsLogic.askMangaUpdates(Known(12, "mangadex", 0), releasing = false, now) shouldBe true

        val stated = Known(13, "mangaupdates", now - 13 * day, mu = 13, muAt = now - 13 * day)
        VolumeCountsLogic.askMangaUpdates(stated, releasing = true, now) shouldBe false
        VolumeCountsLogic.askMangaUpdates(stated.copy(muAt = now - 14 * day), releasing = true, now) shouldBe true
        VolumeCountsLogic.askMangaUpdates(stated.copy(muAt = now - 14 * day), releasing = false, now) shouldBe false

        VolumeCountsLogic.askMangaUpdates(stated.copy(muAt = 1, muDone = true), releasing = true, now) shouldBe false

        VolumeCountsLogic.askMangaUpdates(Known(muAt = now - 29 * day), releasing = true, now) shouldBe false
        VolumeCountsLogic.askMangaUpdates(Known(muAt = now - 30 * day), releasing = true, now) shouldBe true

        VolumeCountsLogic.shouldAsk(stated, now) shouldBe false
        VolumeCountsLogic.shouldAsk(Known(muAt = now), now) shouldBe true
    }

    @Test
    fun `counts leave out asked-only titles`() {
        VolumeCountsLogic.countsOf(mapOf(1L to Known(8), 2L to Known(null, "mangadex", 5))) shouldBe mapOf(1L to 8)
    }

    @Test
    fun `the one-time reset drops what coverage said and keeps the rest`() {
        val known = mapOf(
            1L to Known(30, "coverage", 5),
            2L to Known(30, "coverage", 5, mu = 13, muAt = 4),
            3L to Known(12, "mangadex", 5),
            4L to Known(13, "mangaupdates", 5, mu = 13, muAt = 4),
        )
        VolumeCountsLogic.withoutCoverage(known) shouldBe mapOf(
            1L to Known(null, "", 0),
            2L to Known(13, "mangaupdates", 5, mu = 13, muAt = 4),
            3L to known[3L],
            4L to known[4L],
        )
        VolumeCountsLogic.shouldAsk(VolumeCountsLogic.withoutCoverage(known)[1L], 31 * day) shouldBe true
        VolumeCountsLogic.withoutCoverage(VolumeCountsLogic.withoutCoverage(known)) shouldBe VolumeCountsLogic.withoutCoverage(known)
    }
}
