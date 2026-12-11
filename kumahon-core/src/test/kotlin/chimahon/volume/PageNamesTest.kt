package chimahon.volume

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PageNamesTest {

    @Test
    fun `numbers sort by value and case is ignored`() {
        val names = listOf("10.jpg", "2.jpg", "B.jpg", "a.jpg", "1.jpg", "009.jpg", "p-02.png", "P-1.png")
        assertEquals(
            listOf("1.jpg", "2.jpg", "009.jpg", "10.jpg", "a.jpg", "B.jpg", "P-1.png", "p-02.png"),
            PageNames.order(names) { it },
        )
    }

    @Test
    fun `archive paths sort as whole strings`() {
        val names = listOf("ch2/10.png", "ch10/1.png", "ch2/9.png", "cover.png")
        assertEquals(
            listOf("ch2/9.png", "ch2/10.png", "ch10/1.png", "cover.png"),
            PageNames.order(names) { it },
        )
    }

    @Test
    fun `equal keys keep their order`() {
        val items = listOf("A.png" to 1, "a.png" to 2, "a.PNG" to 3)
        assertEquals(items, PageNames.order(items) { it.first.substringBefore('.') })
    }

    @Test
    fun `image names are the known lowercase extensions and cbi`() {
        listOf("1.jpg", "1.png", "1.webp", "1.avif", "1.gif", "1.heif", "1.jxl", "x.cbi", "x.CBI", "d/x.png")
            .forEach { assertTrue(PageNames.hasImageName(it), it) }
        listOf("1.JPG", "1.jpeg", "notes.txt", "ComicInfo.xml", "noext", "a.png/b", "").forEach { assertFalse(PageNames.hasImageName(it), it) }
        assertFalse(PageNames.hasImageName(null))
    }
}
