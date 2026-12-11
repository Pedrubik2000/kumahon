package chimahon.mine

import chimahon.mine.MineResult.Added
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MineTest {
    private class OwnFake : MineTarget {
        val words = mutableListOf<String>()
        var calls = 0
        var boom = false
        override suspend fun add(card: MineCard, locks: WordLocks, count: () -> Unit): MineResult {
            calls++
            if (boom) error("store closed")
            return locks.withLock("own\u0000${card.word}") {
                val fresh = card.word !in words
                yield()
                if (fresh) words += card.word
                if (fresh) count()
                Added(words.indexOf(card.word).toLong(), fresh)
            }
        }
        override suspend fun delete(id: Long): Boolean? = words.removeAt(id.toInt()).let { true }
    }

    private class AnkiFake(val answer: MineResult) : MineTarget {
        var calls = 0
        override suspend fun add(card: MineCard, locks: WordLocks, count: () -> Unit): MineResult {
            calls++
            if (answer is Added) count()
            return answer
        }
        override suspend fun delete(id: Long): Boolean? = false
    }

    private class Rig {
        var counted = 0
        var hub = 0
        var peer = 0
        val log = mutableListOf<String>()
        var statsBoom = false
        val locks = WordLocks()
        val mine = Mine(
            stats = { if (statsBoom) error("disk full"); counted++ },
            syncHub = { hub++ },
            syncKumapie = { peer++ },
            log = { log += it },
            locks = locks,
        )
        val own = OwnFake()
        fun run(
            anki: MineResult,
            word: String = "猫",
            kumapie: Boolean = false,
            ankiEnabled: Boolean = true,
            forceOpen: Boolean = false,
            target: AnkiFake = AnkiFake(anki),
        ): MineResult = runBlocking {
            mine.mine(MineCard(word, "ねこ", "猫が好き", null, null, null), target, own, kumapie, ankiEnabled, forceOpen)
        }
    }

    @Test
    fun ankiNoteIsCountedOnceAndTheOwnCardRidesAlongUncounted() {
        val r = Rig()
        val answer = r.run(Added(7))
        assertEquals(Added(7), answer)
        assertEquals(1, r.counted)
        assertEquals(listOf("猫"), r.own.words)
        assertEquals(1, r.hub)
    }

    @Test
    fun ankiNotConfiguredMakesTheOwnCardCountsItOnceAndGivesUndo() {
        val r = Rig()
        val first = r.run(MineResult.NotConfigured) as Added
        assertTrue(first.own && first.fresh)
        assertNotNull(first.undo)
        assertEquals(1, r.counted)
        val again = r.run(MineResult.NotConfigured) as Added
        assertTrue(again.own)
        assertNull(again.undo)
        assertEquals(1, r.counted)
        assertEquals(listOf("猫"), r.own.words)
    }

    @Test
    fun ankiDeniedBehavesAsNotConfigured() {
        val r = Rig()
        val a = r.run(MineResult.Denied) as Added
        assertTrue(a.own)
        assertEquals(1, r.counted)
    }

    @Test
    fun ankiFailedStillMakesAndCountsTheOwnCardButAnswersTheFailure() {
        val r = Rig()
        assertEquals(MineResult.Failed("x"), r.run(MineResult.Failed("x")))
        assertEquals(1, r.counted)
        assertEquals(listOf("猫"), r.own.words)
    }

    @Test
    fun ankiDuplicateKeepsItsAnswerAndTheOwnCardIsNotCounted() {
        val r = Rig()
        assertEquals(MineResult.Duplicate(3), r.run(MineResult.Duplicate(3)))
        assertEquals(0, r.counted)
        assertEquals(listOf("猫"), r.own.words)
    }

    @Test
    fun ankiOffGoesToTheOwnStoreOnlyAndNeverCallsAnki() {
        val r = Rig()
        val anki = AnkiFake(Added(1))
        val a = r.run(Added(1), ankiEnabled = false, target = anki) as Added
        assertEquals(0, anki.calls)
        assertTrue(a.own)
        assertEquals(1, r.counted)
    }

    @Test
    fun opening_neverMinesAnythingElse() {
        val r = Rig()
        assertEquals(MineResult.Open(5), r.run(MineResult.Open(5)))
        assertEquals(MineResult.Open(5), r.run(MineResult.Open(5), forceOpen = true))
        assertEquals(0, r.own.calls)
        assertEquals(0, r.counted)
    }

    @Test
    fun openingWithAnkiOffIsNotConfigured() {
        val r = Rig()
        val anki = AnkiFake(Added(1))
        assertEquals(MineResult.NotConfigured, r.run(Added(1), ankiEnabled = false, forceOpen = true, target = anki))
        assertEquals(0, anki.calls + r.own.calls)
    }

    @Test
    fun withKumapieAnAnkiNoteGetsAnUncountedOwnCardAndAPeerSync() {
        val r = Rig()
        assertEquals(Added(9), r.run(Added(9), kumapie = true))
        assertEquals(listOf("猫"), r.own.words)
        assertEquals(1, r.counted)
        assertEquals(1, r.peer)
        assertEquals(0, r.hub)
    }

    @Test
    fun withKumapieAnAnkiFailureMakesNoOwnCard() {
        val r = Rig()
        assertEquals(MineResult.Failed("x"), r.run(MineResult.Failed("x"), kumapie = true))
        assertEquals(MineResult.NotConfigured, r.run(MineResult.NotConfigured, kumapie = true))
        assertEquals(0, r.own.calls)
        assertEquals(0, r.counted)
    }

    @Test
    fun ankiOffWithKumapieStillUsesTheOwnStore() {
        val r = Rig()
        val a = r.run(Added(1), kumapie = true, ankiEnabled = false) as Added
        assertTrue(a.own)
        assertEquals(1, r.counted)
        assertEquals(0, r.peer)
    }

    @Test
    fun twoQuickTapsOnOneWordAreOneCardAndOneCount() {
        val r = Rig()
        val answers = runBlocking {
            (1..2).map { async { r.mine.mine(MineCard("猫", "ねこ", "s", null, null, null), AnkiFake(MineResult.NotConfigured), r.own, false, true, false) } }.awaitAll()
        }.map { it as Added }
        assertEquals(1, answers.count { it.fresh })
        assertEquals(1, answers.count { it.undo != null })
        assertEquals(1, r.counted)
        assertEquals(1, r.own.words.size)
    }

    @Test
    fun undoDeletesTheNewCardAndTheCountStaysAsItWas() {
        val r = Rig()
        val a = r.run(MineResult.NotConfigured) as Added
        assertEquals(true, runBlocking { a.undo!!.run() })
        assertTrue(r.own.words.isEmpty())
        assertEquals(1, r.counted)
    }

    @Test
    fun anOwnStoreFailureAnswersWhatAnkiSaidAndSyncsNothing() {
        val r = Rig()
        r.own.boom = true
        assertEquals(MineResult.NotConfigured, r.run(MineResult.NotConfigured))
        assertEquals(0, r.hub)
        assertEquals(1, r.log.size)
    }

    @Test
    fun aStatsFailureOnTheOwnCardIsLoggedNotFatal() {
        val r = Rig()
        r.statsBoom = true
        val a = r.run(MineResult.NotConfigured) as Added
        assertTrue(a.own)
        assertFalse(r.log.isEmpty())
    }
}
