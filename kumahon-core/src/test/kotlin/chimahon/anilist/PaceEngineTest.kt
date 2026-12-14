package chimahon.anilist

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

class PaceEngineTest {

    private val saved = HashMap<Long, String>()
    private val sent = ArrayList<Pair<Long, Int>>()
    private var live: Int? = 4
    private var online = true

    private fun engine() = PaceEngine(
        CoroutineScope(Dispatchers.Unconfined),
        object : PaceStorage {
            override fun readAll() = saved.toMap()
            override fun write(key: Long, raw: String) { saved[key] = raw }
            override fun backup(key: Long, raw: String, error: Throwable) { saved.remove(key) }
        },
        object : PaceRemote {
            override fun cached(mediaId: Long) = 2
            override suspend fun live(mediaId: Long) = live
            override suspend fun set(mediaId: Long, chapter: Int) = online.also { if (it) sent += mediaId to chapter }
        },
    ).also { runBlocking { it.loaded.await() } }

    @Test
    fun `plus one counts from the highest of cached and live and sends it`() {
        val e = engine()
        val said = ArrayList<String?>()
        e.press(9, 9, 9, 1, 1, 0, 3) { said += it } shouldBe true
        sent shouldBe listOf(9L to 5)
        said shouldBe listOf("Chapter 5 marked")
        e.of(9).pending shouldBe null
    }

    @Test
    fun `offline keeps the chapter pending and flush sends it later`() {
        val e = engine()
        online = false
        e.press(9, 9, 9, 1, 1, 0, 3) { } 
        e.of(9).pending shouldBe 5
        online = true
        runBlocking { e.flush(9, 9) }
        sent shouldBe listOf(9L to 5)
        e.of(9).pending shouldBe null
    }

    @Test
    fun `a locked series refuses plus one and undo goes back`() {
        val e = engine()
        e.update(9) { it.copy(on = true, lockUntil = System.currentTimeMillis() + 60_000) }
        e.press(9, 9, 9, 1, 1, 0, 3) { } shouldBe false
        e.undo(9, 9)
        sent shouldBe listOf(9L to 0)
        e.of(9).lockUntil shouldBe 0
    }

    @Test
    fun `state survives a restart`() {
        engine().setChapter(9, 9, 7) { }
        engine().of(9).pending shouldBe null
        saved.containsKey(9) shouldBe true
    }
}
