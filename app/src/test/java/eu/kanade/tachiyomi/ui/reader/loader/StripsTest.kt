package eu.kanade.tachiyomi.ui.reader.loader

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class StripsTest {
    @Test
    fun `a chapter served as one tall image is cut into its pages`() {
        Strips.count(822, 1200) shouldBe 1
        Strips.count(1644, 1200) shouldBe 1
        Strips.count(822, 2466) shouldBe 1
        Strips.count(822, 24000) shouldBe 20
        Strips.count(822, 22800) shouldBe 19
        Strips.count(0, 0) shouldBe 1
        val rows = (0 until 20).map { Strips.rows(24000, it, 20) }
        rows.first() shouldBe (0 until 1200)
        rows.last().last shouldBe 23999
        rows.zipWithNext().all { (a, b) -> a.last + 1 == b.first } shouldBe true
    }

    @Test
    fun `a slice address keeps the image address and its place`() {
        val image = "https://example.org:183/d/a/b"
        val url = Strips.url(image, 3, 20)
        Strips.image(url) shouldBe image
        Strips.part(url) shouldBe (3 to 20)
        Strips.image(image) shouldBe image
        Strips.part(image) shouldBe null
        Strips.part("$image#strip=20/20") shouldBe null
    }
}
