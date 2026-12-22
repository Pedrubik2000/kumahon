package eu.kanade.tachiyomi.data.mangadex

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ChapterListsTest {
    private fun parse(content: String, title: String = "Series") = ChapterLists.parse(
        """<title>List of Series chapters - Wikipedia</title><table>
        <tr><th id="vol11">11</th></tr><tr><td>$content</td></tr>
        </table><ol start="98"><li>Uncollected</li></ol>""",
        title,
    )

    @Test
    fun `numbered columns belong to the preceding volume`() {
        val body = """<ol start="86"><li>A</li><li>B</li></ol><ol start="88"><li>C</li></ol>"""
        parse(body) shouldBe mapOf(86 to 11, 87 to 11, 88 to 11)
        parse(body, "Another").isEmpty() shouldBe true
        parse(body.replace("88", "89")).isEmpty() shouldBe true
    }

    @Test
    fun `explicit numbers and ranges exclude unnumbered extras`() {
        parse("<ul><li>86. A</li><li>87. B</li><li>Extra</li></ul>") shouldBe mapOf(86 to 11, 87 to 11)
        parse("<ul><li>Days 89: A</li></ul>") shouldBe mapOf(89 to 11)
        parse("<ul><li>Mission: 67–68</li></ul>") shouldBe mapOf(67 to 11, 68 to 11)
    }

    @Test
    fun `only compatible lists can fill gaps and fractional chapters stay intact`() {
        val known = mapOf(85.0 to 10, 85.5 to 10, 225.0 to 26)
        val listed = mapOf(85 to 10, 86 to 11, 220 to 26, 225 to 26)
        ChapterLists.fill(known, listed) shouldBe known + mapOf(86.0 to 11, 220.0 to 26)
        ChapterLists.fill(known, listed - 225) shouldBe known
        ChapterLists.fill(known, listed + (225 to 25)) shouldBe known
    }
}
