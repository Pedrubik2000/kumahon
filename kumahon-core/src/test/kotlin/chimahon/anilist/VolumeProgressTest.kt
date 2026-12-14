package chimahon.anilist

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class VolumeProgressTest {

    @Test
    fun `a higher volume goes up and planning becomes current with a start date`() {
        val r = VolumeProgress.raise(ALVolumeEntry("PLANNING", 0, false), 3, 1_700_000_000_000L)!!
        r.volume shouldBe 3
        r.status shouldBe "CURRENT"
        r.startedAt shouldBe 1_700_000_000_000L
    }

    @Test
    fun `never down and never equal`() {
        VolumeProgress.raise(ALVolumeEntry("CURRENT", 5, true), 4, 0) shouldBe null
        VolumeProgress.raise(ALVolumeEntry("CURRENT", 5, true), 5, 0) shouldBe null
    }

    @Test
    fun `completed and current keep their status and a set start date is not sent`() {
        VolumeProgress.raise(ALVolumeEntry("COMPLETED", 5, true), 6, 0)!!.status shouldBe null
        VolumeProgress.raise(ALVolumeEntry("CURRENT", 5, true), 6, 0)!!.status shouldBe null
        val r = VolumeProgress.raise(ALVolumeEntry("PLANNING", 1, true), 2, 99)!!
        r.startedAt shouldBe null
        r.status shouldBe "CURRENT"
    }

    @Test
    fun `paused becomes current`() {
        VolumeProgress.raise(ALVolumeEntry("PAUSED", 1, true), 2, 0)!!.status shouldBe "CURRENT"
    }
}
