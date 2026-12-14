package chimahon.mine

import kumahub.srs.CardWire
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class KumapieWireTest {
    private val m = MineCard("猫", "ねこ", "猫がいる", "Show", "1", null)

    @Test
    fun `a mined word becomes one kumapie card with its reading and picture`() {
        val plain = KumapieWire.card(m, "cat", null, 5)!!
        val pic = KumapieWire.card(m, "cat", "kumahon_5_1.webp", 5)!!
        assertEquals(plain.key, pic.key)
        assertEquals("ねこ", JSONObject(plain.fields).getString("Reading"))
        assertEquals(false, JSONObject(plain.fields).has("Image"))
        assertEquals(setOf("kumahon_5_1.webp"), CardWire.media(pic.fields))
        assertEquals("kumahon", plain.tags)
    }

    @Test
    fun `the context names the place and the picture or null`(): Unit {
        val c = KumapieWire.context(m, null, 7).json()
        assertEquals(listOf(7L, "Show", "1", "猫がいる"), listOf(c.getLong("time"), c.getString("title"), c.getString("volume"), c.getString("sentence")))
        assertEquals(true, c.isNull("page"))
        assertEquals(true, c.isNull("image"))
        val bare = KumapieWire.context(MineCard("猫", "ねこ", "s", null, null, null), "p.webp", 7).json()
        assertEquals(true, bare.isNull("title"))
        assertEquals("p.webp", bare.getString("image"))
    }
}
