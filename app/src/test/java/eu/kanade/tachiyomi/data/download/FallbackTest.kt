package eu.kanade.tachiyomi.data.download

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

class FallbackTest {

    private class FakeLinks(private val dead: Set<String> = emptySet()) : PackLinks {
        val log = mutableListOf<String>()
        override suspend fun open(c: Candidate): PackFiles {
            log += "open ${c.source}"
            if (c.url in dead) throw DeadLinkException("gone", gone = true)
            return c.url to listOf("${c.url}.zip" to c.url)
        }
        override suspend fun dead(c: Candidate, e: DeadLinkException) { log += "dead ${c.source}" }
        override suspend fun learn(c: Candidate, promised: Set<Int>) { log += "learn ${c.source} $promised" }
        override suspend fun status(text: String) {}
    }

    @Test
    fun `a dead first link falls back to the next source that holds only wanted volumes`() = runBlocking<Unit> {
        val links = FakeLinks(dead = setOf("a"))
        val candidates = listOf(
            Candidate(1, "a", setOf(1, 2)),
            Candidate(2, "big", setOf(1, 2, 3)),
            Candidate(3, "b", setOf(1, 2)),
        )
        val (i, files) = Fallback(candidates, setOf(1, 2), links).first()
        i shouldBe 2
        files.first shouldBe "b"
        links.log shouldBe listOf("open 1", "dead 1", "open 3")
    }

    @Test
    fun `the last dead link ends the job`() {
        val links = FakeLinks(dead = setOf("a", "b"))
        val candidates = listOf(Candidate(1, "a", setOf(1)), Candidate(2, "b", setOf(1)))
        shouldThrow<DeadLinkException> { runBlocking { Fallback(candidates, setOf(1), links).first() } }
        links.log shouldBe listOf("open 1", "dead 1", "open 2", "dead 2")
    }

    @Test
    fun `missing volumes come from other sources, a bigger pack and a magnet are not fetched without asking`() = runBlocking<Unit> {
        val links = FakeLinks(dead = setOf("dead"))
        val candidates = listOf(
            Candidate(1, "first", setOf(1, 2, 3)),
            Candidate(2, "big", setOf(2, 3, 4)),
            Candidate(3, "magnet:?xt=x", setOf(2)),
            Candidate(4, "dead", setOf(2)),
            Candidate(5, "two", setOf(2)),
            Candidate(6, "three", setOf(3)),
            Candidate(7, "never", setOf(3)),
        )
        val here = mutableSetOf(1)
        val fetched = mutableListOf<String>()
        val outcome = Fallback(candidates, setOf(1, 2, 3), links).fill(
            first = 0,
            fetch = { fetched += it.first; here += mapOf("two" to 2, "three" to 3).getValue(it.first) },
            missingNow = { setOf(1, 2, 3) - here },
        )
        fetched shouldBe listOf("two", "three")
        outcome shouldBe Fallback.Outcome(emptySet(), listOf(1L, 5L, 6L))
        links.log shouldBe listOf(
            "learn 1 [1, 2, 3]",
            "open 4", "dead 4",
            "open 5", "learn 5 [2]",
            "open 6", "learn 6 [3]",
        )
    }

    @Test
    fun `a job without wanted volumes neither learns nor falls back`() = runBlocking<Unit> {
        val links = FakeLinks()
        val outcome = Fallback(listOf(Candidate(1, "a", null), Candidate(2, "b", null)), emptySet(), links)
            .fill(0, fetch = { error("no fetch") }, missingNow = { error("not asked") })
        outcome shouldBe Fallback.Outcome(emptySet(), listOf(1L))
        links.log shouldBe emptyList()
    }

    @Test
    fun `files picked by hand have no candidates and only report what is missing`() = runBlocking<Unit> {
        val outcome = Fallback(emptyList(), setOf(4), FakeLinks()).fill(0, fetch = {}, missingNow = { setOf(4) })
        outcome shouldBe Fallback.Outcome(setOf(4), emptyList())
    }
}
