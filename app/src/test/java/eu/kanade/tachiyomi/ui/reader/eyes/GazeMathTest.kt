package eu.kanade.tachiyomi.ui.reader.eyes

import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.floats.shouldBeGreaterThan
import io.kotest.matchers.floats.shouldBeLessThan
import org.junit.jupiter.api.Test
import kotlin.random.Random

class GazeMathTest {

    private fun data(): List<GazeSample> {
        val rnd = Random(7)
        return (0 until 90).map { i ->
            val a = rnd.nextDouble(0.3, 0.7)
            val b = rnd.nextDouble(-0.2, 0.2)
            val c = rnd.nextDouble(0.0, 1.0)
            GazeSample(doubleArrayOf(a, b, c), 4000 * a - 1500 * b + 100, 2500 * b + 800 * c + 50, i / 10)
        }
    }

    @Test
    fun `fit recovers a known linear map`() {
        val model = GazeFit.fit(data())!!
        val (x, y) = model.predict(doubleArrayOf(0.5, 0.1, 0.4))
        x shouldBe (4000 * 0.5 - 1500 * 0.1 + 100 plusOrMinus 3.0)
        y shouldBe (2500 * 0.1 + 800 * 0.4 + 50 plusOrMinus 3.0)
    }

    @Test
    fun `leave-one-dot-out error of exact data is small`() {
        GazeFit.looError(data())!! shouldBe (0.0 plusOrMinus 10.0)
    }

    @Test
    fun `too few samples cannot fit`() {
        GazeFit.fit(data().take(5)) shouldBe null
    }

    @Test
    fun `half written and garbage lines are skipped`() {
        val points = parseEyePoints(listOf("3,450,120,1000", "3,450,120,", "x,1,2,3", "", "4,10,20,2000", "5,1"))
        points.map { it.page } shouldBe listOf(3, 4)
    }

    @Test
    fun `heat peaks where the points are`() {
        val points = List(20) { EyePoint(0, 0.5f, 0.5f, it * 66L) }
        val grid = EyeHeat.grid(points, 40, 56)
        grid[28 * 40 + 20] shouldBeGreaterThan 0.9f
        grid[0] shouldBeLessThan 0.01f
        EyeHeat.seconds(points) shouldBe (1.32f plusOrMinus 0.01f)
    }

    @Test
    fun `heat colours run from faint blue to red`() {
        EyeHeat.color(0f) shouldBe 0x303B82F6
        EyeHeat.color(1f) shouldBe 0xD2EF4444.toInt()
        ((EyeHeat.color(0.5f) ushr 24) > 0x96) shouldBe true
    }

    @Test
    fun `smoothing moves part way and resets after a gap`() {
        val s = GazeSmooth.step(0.0 to 0.0, 300.0 to 300.0, 300)
        s.first shouldBe (189.6 plusOrMinus 0.5)
        GazeSmooth.step(0.0 to 0.0, 300.0 to 300.0, 2000) shouldBe (300.0 to 300.0)
        GazeSmooth.step(null, 5.0 to 6.0, 10) shouldBe (5.0 to 6.0)
    }
}
