package chimahon.anilist

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class VolumeProgressTest {

    private val none = ALFuzzyDate(null, null, null)

    private fun item(status: String, volumes: Int?, started: ALFuzzyDate = none) = ALUserListItem(
        7, status, 80, 12, started, none,
        ALSearchItem(1, ALItemTitle("t"), ItemCover(""), null, null, null, none, null, null, null),
        false, volumes,
    )

    @Test
    fun `a higher volume goes up and planning becomes current with a start date`() {
        val r = VolumeProgress.raise(item("PLANNING", null), 3, 1_700_000_000_000L)!!
        r.volume shouldBe 3
        r.status shouldBe "CURRENT"
        r.startedAt shouldBe 1_700_000_000_000L
        r.score shouldBe 80
    }

    @Test
    fun `never down and never equal`() {
        VolumeProgress.raise(item("CURRENT", 5), 4, 0) shouldBe null
        VolumeProgress.raise(item("CURRENT", 5), 5, 0) shouldBe null
    }

    @Test
    fun `completed stays completed and a set start date is kept`() {
        VolumeProgress.raise(item("COMPLETED", 5), 6, 0)!!.status shouldBe "COMPLETED"
        val r = VolumeProgress.raise(item("PLANNING", 1, ALFuzzyDate(2026, 1, 2)), 2, 99)!!
        r.startedAt shouldBe ALFuzzyDate(2026, 1, 2).toEpochMilli()
    }
}
