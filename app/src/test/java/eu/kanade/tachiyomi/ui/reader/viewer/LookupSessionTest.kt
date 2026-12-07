package eu.kanade.tachiyomi.ui.reader.viewer

import chimahon.DictionaryRepository
import chimahon.LookupResult
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class LookupSessionTest {

    private fun hit(expression: String): LookupResult = mockk(relaxed = true) {
        every { matched } returns expression
        every { term.expression } returns expression
    }

    private fun result(vararg expressions: String) =
        DictionaryRepository.LookupResult2(expressions.map(::hit), emptyList(), emptyMap(), null)

    private class FakeSource(val answer: (String) -> DictionaryRepository.LookupResult2) : LookupSource {
        val queries = mutableListOf<String>()
        override fun lookup(query: String) = answer(query).also { queries += query }
        override fun loadMedia(query: String, results: List<LookupResult>) = emptyMap<String, String>()
        override suspend fun checkExisting(expressions: List<String>) = expressions.toSet()
    }

    private fun TestScope.session(): LookupSession {
        val d = StandardTestDispatcher(testScheduler)
        return LookupSession(CoroutineScope(d), initialLoading = true, io = d, main = d, compute = d)
    }

    private fun env(source: LookupSource, anki: Boolean = false, starts: MutableList<Unit> = mutableListOf()) =
        LookupEnv(source, anki, { it }, null) { starts += Unit }

    @Test
    fun `a lookup pushes one frame and stops loading`() = runTest {
        val s = session()
        val starts = mutableListOf<Unit>()
        s.push("給食", env(FakeSource { result("給食") }, starts = starts), sentenceContext = "給食センター", sentenceOffsetContext = 0)
        testScheduler.advanceUntilIdle()
        s.stack.stack.size shouldBe 1
        s.stack.currentFrame?.query shouldBe "給食"
        s.isLoading shouldBe false
        starts.size shouldBe 1
    }

    @Test
    fun `a newer lookup drops the older result`() = runTest {
        val s = session()
        val slow = CompletableDeferred<DictionaryRepository.LookupResult2>()
        val e = env(FakeSource { result(it) })
        s.push("古い", e, sentenceContext = "", sentenceOffsetContext = 0, deferredResult = slow)
        s.push("新しい", e, sentenceContext = "", sentenceOffsetContext = 0)
        testScheduler.advanceUntilIdle()
        slow.complete(result("古い"))
        testScheduler.advanceUntilIdle()
        s.stack.stack.map { it.query } shouldBe listOf("新しい")
    }

    @Test
    fun `a recursive lookup skips ascii and empty results`() = runTest {
        val s = session()
        val source = FakeSource { if (it == "猫") result("猫") else result() }
        val e = env(source)
        s.push("abc", e, isRecursive = true, sentenceContext = "", sentenceOffsetContext = 0)
        s.push("ㇰㇱㇲ", e, isRecursive = true, sentenceContext = "", sentenceOffsetContext = 0)
        s.push("猫", e, isRecursive = true, sentenceContext = "", sentenceOffsetContext = 0)
        source.queries shouldBe listOf("ㇰㇱㇲ", "猫")
        s.stack.stack.map { it.query } shouldBe listOf("猫")
    }

    @Test
    fun `entry jsons push a frame without a lookup`() = runTest {
        val s = session()
        val source = FakeSource { result() }
        s.push("字", env(source), sentenceContext = "", sentenceOffsetContext = 0, entryJsons = listOf("{}"))
        source.queries shouldBe emptyList()
        s.stack.currentFrame?.entryJsons shouldBe listOf("{}")
        s.isLoading shouldBe false
    }

    @Test
    fun `the anki check patches the frame`() = runTest {
        val s = session()
        s.push("給食", env(FakeSource { result("給食") }, anki = true), sentenceContext = "", sentenceOffsetContext = 0)
        testScheduler.advanceUntilIdle()
        s.stack.currentFrame?.existingExpressions shouldBe setOf("給食")
    }

    @Test
    fun `clear bumps the generation and empties the stack`() = runTest {
        val s = session()
        s.push("給食", env(FakeSource { result("給食") }), sentenceContext = "", sentenceOffsetContext = 0)
        testScheduler.advanceUntilIdle()
        val before = s.lookupGeneration
        s.clear()
        s.lookupGeneration shouldBe before + 1
        s.stack.stack.size shouldBe 0
        s.lastRenderedLookupGeneration shouldBe -1
    }
}
