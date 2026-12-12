package chimahon.srs

import chimahon.mine.KumapieWire
import kumahub.srs.CardWire
import kumahub.srs.Srs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KumapieCardsTest {
    @Test
    fun picksTheFirstInstalledAuthorityOrNone() {
        assertEquals("io.github.pedrubik2000.kumapie.cards", KumapieCards.authorityOf { true })
        assertEquals("io.github.pedrubik2000.kumapie.cards.debug", KumapieCards.authorityOf { it.endsWith(".debug") })
        assertNull(KumapieCards.authorityOf { false })
    }

    @Test
    fun aFailedAnswerKeepsItsIdForTheRetry() {
        val retry = HashMap<Long, Long>()
        val first = KumapieCards.answerId(retry, 7, 1_000)
        assertEquals(1_000L, first / 1000)
        retry[7] = first
        assertEquals(first, KumapieCards.answerId(retry, 7, 9_000))
        assertTrue(retry.isEmpty())
        assertEquals(9_000L, KumapieCards.answerId(retry, 7, 9_000) / 1000)
        retry[7] = first
        assertEquals(700_000L, KumapieCards.answerId(retry, 7, 700_000) / 1000)
    }

    @Test
    fun theWireOfAMinedWordHasItsKeyAndNamesItsImage() {
        val plain = KumapieWire.card("猫", "ねこ", "猫がいる", "cat", "Show", "1", null, 5)!!
        val pic = KumapieWire.card("猫", "ねこ", "猫がいる", "cat", "Show", "1", "kumahon_5_1.webp", 5)!!
        assertEquals(plain.key, pic.key)
        assertEquals(plain, CardWire.read(CardWire.json(plain)))
        assertEquals(setOf("kumahon_5_1.webp"), CardWire.media(pic.fields))
        assertTrue(CardWire.safe(KumapieCards.imageName(1_700_000_000_000)))
    }

    @Test
    fun undoTagsTheCardDeletedWithANewerModified() {
        val w = KumapieWire.card("猫", "ねこ", "", "", null, null, null, 100)!!
        val gone = KumapieCards.deleted(w, 50)
        assertEquals("kumahon ${Srs.DELETED}", gone.tags)
        assertEquals(101L, gone.modified)
        assertEquals(gone.tags, KumapieCards.deleted(gone, 500).tags)
        assertNotEquals(w.modified, gone.modified)
    }
}
