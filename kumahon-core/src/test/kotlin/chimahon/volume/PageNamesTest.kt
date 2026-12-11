package chimahon.volume

import net.greypanther.natsort.CaseInsensitiveSimpleNaturalComparator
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
            listOf("cover.png", "ch2/9.png", "ch2/10.png", "ch10/1.png"),
            PageNames.order(names) { it },
        )
    }

    @Test
    fun `equal keys keep their order`() {
        val items = listOf("A.png" to 1, "a.png" to 2, "a.PNG" to 3)
        assertEquals(items, PageNames.order(items) { it.first.substringBefore('.') })
    }

    @Test
    fun `image names are the known extensions in any case and cbi`() {
        listOf("1.JPG", "1.jpeg", "1.jpg", "1.png", "1.webp", "1.avif", "1.gif", "1.heif", "1.jxl", "x.cbi", "x.CBI", "d/x.png")
            .forEach { assertTrue(PageNames.hasImageName(it), it) }
        listOf("notes.txt", "ComicInfo.xml", "noext", "a.png/b", "").forEach { assertFalse(PageNames.hasImageName(it), it) }
        assertFalse(PageNames.hasImageName(null))
    }

    private val bs = 92.toChar()

    @Test
    fun `cover goes first and the rest keeps its order`() {
        val shop = "[Shop] Hanako_01_$bs"
        val names = listOf("010", "000", "001", "!cover").map { "$shop$it.jpeg" }
        assertEquals(listOf("!cover", "000", "001", "010").map { "$shop$it.jpeg" }, PageNames.order(names) { it })
        assertEquals(listOf("cover.jpg", "1.jpg", "2.jpg"), PageNames.order(listOf("2.jpg", "1.jpg", "cover.jpg")) { it })
        assertEquals(listOf("a/!cover.jpg", "001.png"), PageNames.order(listOf("001.png", "a/!cover.jpg")) { it })
    }

    @Test
    fun `only a base name of cover counts`() {
        listOf("cover.jpg", "!cover.jpeg", "_COVER.png", "d/cover.jpg", "d$bs!cover.jpeg", "cover").forEach { assertTrue(PageNames.isCover(it), it) }
        listOf("covers.jpg", "front_cover.jpg", "00_cover.jpg", "cover2.jpg", "cover/1.jpg", "discover.jpg").forEach { assertFalse(PageNames.isCover(it), it) }
    }

    @Test
    fun `without a cover the order is the old natural order`() {
        val names = listOf("10.jpg", "2.jpg", "B.jpg", "a.jpg", "1.jpg", "009.jpg", "!x.jpg")
        val c = CaseInsensitiveSimpleNaturalComparator.getInstance<String>()
        assertEquals(names.sortedWith { a, b -> c.compare(a, b) }, PageNames.order(names) { it })
        assertFalse(PageNames.coverMovesFirst(names))
    }

    @Test
    fun `the natural comparator sorts punctuation after digits so !cover was last`() {
        val c = CaseInsensitiveSimpleNaturalComparator.getInstance<String>()
        val names = listOf("[Shop] Hanako_01_$bs!cover.jpeg", "[Shop] Hanako_01_${bs}000.jpeg", "[Shop] Hanako_01_${bs}183.jpeg")
        assertEquals(names[0], names.sortedWith { a, b -> c.compare(a, b) }.last())
        assertTrue(PageNames.coverMovesFirst(names))
        assertFalse(PageNames.coverMovesFirst(names.drop(1)))
        assertFalse(PageNames.coverMovesFirst(listOf("cover.jpg", "d.jpg")))
    }
}
