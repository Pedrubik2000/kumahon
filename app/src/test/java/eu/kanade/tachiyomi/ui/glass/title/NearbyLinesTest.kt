package eu.kanade.tachiyomi.ui.glass.title

import chimahon.nearby.NearbyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class NearbyLinesTest {
    private val x3dl = 11L
    private val nyaa = 22L

    @Test
    fun `a pack the device gives whole is no pack line`() {
        val dev = { _: Long, v: Int -> if (v in 1..6) "Galaxy Tab" else null }
        NearbyLines.lines(listOf(Pack(x3dl, (1..6).toList())), emptySet(), dev) shouldBe
            listOf(FetchLine.Device("Galaxy Tab", (1..6).toList()))
    }

    @Test
    fun `the pack line keeps only what the device does not give`() {
        val dev = { _: Long, v: Int -> if (v in 1..3) "Galaxy Tab" else null }
        NearbyLines.lines(listOf(Pack(x3dl, (1..6).toList())), setOf(1), dev) shouldBe listOf(
            FetchLine.Device("Galaxy Tab", listOf(2, 3)),
            FetchLine.FromPack(Pack(x3dl, (1..6).toList()), listOf(4, 5, 6), emptyList(), rest = true),
        )
    }

    @Test
    fun `no device means the old lines`() {
        val none = { _: Long, _: Int -> null }
        NearbyLines.lines(listOf(Pack(x3dl, listOf(1, 2)), Pack(nyaa, listOf(3))), setOf(2), none) shouldBe listOf(
            FetchLine.FromPack(Pack(x3dl, listOf(1, 2)), listOf(1), listOf(2), rest = false),
            FetchLine.FromPack(Pack(nyaa, listOf(3)), listOf(3), emptyList(), rest = false),
        )
    }

    @Test
    fun `the row sits at Nearby's rank`() {
        NearbyLines.rank(listOf(x3dl, NearbyOrder.NEARBY, nyaa), listOf(x3dl, nyaa)) shouldBe 1
        NearbyLines.rank(emptyList(), listOf(x3dl, nyaa)) shouldBe 0
    }

    @Test
    fun `the button names the device only when it gives every volume`() {
        val packs = listOf(Pack(x3dl, (1..6).toList()))
        NearbyLines.allFromDevice(listOf(1, 2), packs) { _, v -> if (v < 3) "Tab" else null } shouldBe "Tab"
        NearbyLines.allFromDevice(listOf(1, 4), packs) { _, v -> if (v < 3) "Tab" else null } shouldBe null
    }
}
