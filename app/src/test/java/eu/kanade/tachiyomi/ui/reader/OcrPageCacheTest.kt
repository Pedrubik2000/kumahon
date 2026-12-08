package eu.kanade.tachiyomi.ui.reader

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class OcrPageCacheTest {

    @Test
    fun `the oldest entry goes first past the limit`() = runTest {
        val cache = OcrPageCache<Int, String>(max = 2)
        cache.put(1, "a")
        cache.put(2, "b")
        cache.put(3, "c")
        cache.get(1) shouldBe null
        cache.get(2) shouldBe "b"
        cache.get(3) shouldBe "c"
    }

    @Test
    fun `two loads of one page share one job`() = runTest {
        val cache = OcrPageCache<Int, String>(max = 2)
        val job = CompletableDeferred<String>()
        var starts = 0
        val a = async { cache.load(1) { starts++; job } }
        val b = async { cache.load(1) { starts++; CompletableDeferred("other") } }
        testScheduler.advanceUntilIdle()
        job.complete("page")
        a.await() shouldBe "page"
        b.await() shouldBe "page"
        starts shouldBe 1
    }

    @Test
    fun `a cancelled wait leaves the running job shared`() = runTest {
        val cache = OcrPageCache<Int, String>(max = 2)
        val job = CompletableDeferred<String>()
        var starts = 0
        val left = async { cache.load(1) { starts++; job } }
        testScheduler.advanceUntilIdle()
        left.cancel()
        testScheduler.advanceUntilIdle()
        val back = async { cache.load(1) { starts++; CompletableDeferred("other") } }
        testScheduler.advanceUntilIdle()
        job.complete("page")
        back.await() shouldBe "page"
        starts shouldBe 1
    }

    @Test
    fun `a finished load starts fresh next time`() = runTest {
        val cache = OcrPageCache<Int, String>(max = 2)
        cache.load(1) { CompletableDeferred("first") } shouldBe "first"
        cache.load(1) { CompletableDeferred("second") } shouldBe "second"
    }

    @Test
    fun `a failed load starts fresh next time`() = runTest {
        val cache = OcrPageCache<Int, String>(max = 2)
        val failed = CompletableDeferred<String>().apply { completeExceptionally(IllegalStateException()) }
        runCatching { cache.load(1) { failed } }.isFailure shouldBe true
        cache.load(1) { CompletableDeferred("again") } shouldBe "again"
    }
}
