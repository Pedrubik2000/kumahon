package eu.kanade.tachiyomi.data.download

import eu.kanade.tachiyomi.data.download.Shelf.Spot.InChapter
import eu.kanade.tachiyomi.data.download.Shelf.Spot.InFolder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ShelfTest {

    @Test
    fun `a pack holding one volume under two names keeps the first`() {
        val shelf = Shelf("Title", japanese = true)
        shelf.place("Pack/Title 第04巻.cbz", "Pack", inBundle = true) shouldBe InFolder("第04巻.cbz")
        shelf.place("Pack/Title 4w.cbz", "Pack", inBundle = true) shouldBe null
        shelf.written shouldBe mapOf(4 to "第04巻")
        shelf.skipped.toList() shouldBe listOf(4)
        shelf.held shouldBe setOf(4)
    }

    @Test
    fun `volumes already in the folder are skipped, the others take the folder's style`() {
        val shelf = Shelf("MASHLE", japanese = false, present = setOf(3, 4, 5))
        shelf.place("MASHLE 第03巻.cbz", "x", inBundle = true) shouldBe null
        shelf.place("MASHLE 第01巻.cbz", "x", inBundle = true) shouldBe InFolder("Vol. 01.cbz")
        shelf.skipped.toList() shouldBe listOf(3)
        shelf.held shouldBe setOf(1, 3)
        shelf.numberedSeen shouldBe 2
    }

    @Test
    fun `one picked file without a number becomes the wanted volume`() {
        val shelf = Shelf("Some Title", japanese = true, lone = 3)
        shelf.place("Some Title.cbz", "x") shouldBe InFolder("第03巻.cbz")
        shelf.written shouldBe mapOf(3 to "第03巻")
    }

    @Test
    fun `bundles stay whole, other files are dropped`() {
        val shelf = Shelf("Title")
        shelf.place("Title v01-05.rar", "x") shouldBe InFolder("Title v01-05.rar")
        shelf.place("Title/readme.txt", "x") shouldBe null
        shelf.numberedSeen shouldBe 0
    }

    @Test
    fun `pages of one volume go to its chapter folder, page after page`() {
        val shelf = Shelf("Title", japanese = true)
        shelf.place("Pack/Title 第03巻/001.jpg", "Pack", inBundle = true) shouldBe InChapter("第03巻", "001.jpg")
        shelf.place("Pack/Title 第03巻/002.jpg", "Pack", inBundle = true) shouldBe InChapter("第03巻", "002.jpg")
        shelf.originals shouldBe listOf("Title 第03巻")
        shelf.skipped.toList() shouldBe emptyList()
        shelf.hasNumber("第03巻") shouldBe true
        shelf.hasNumber("Extras") shouldBe false
    }
}
