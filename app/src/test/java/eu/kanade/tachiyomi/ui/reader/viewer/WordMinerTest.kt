package eu.kanade.tachiyomi.ui.reader.viewer

import chimahon.anki.AnkiMediaWarning
import chimahon.anki.AnkiResult
import eu.kanade.tachiyomi.ui.glass.popup.WordMine
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class WordMinerTest {

    private class FakeHost(var current: Boolean = true) : MineHost {
        val marks = mutableListOf<Boolean>()
        var dismissed = 0
        var failures = 0
        override fun setExisting(expression: String, add: Boolean) { marks += add }
        override fun paint() = Unit
        override fun clearColours() = Unit
        override fun isCurrent() = current
        override fun dismiss() { dismissed++ }
        override fun cropTriggered(noteId: Long) = Unit
        override fun warnings(list: List<AnkiMediaWarning>) = Unit
        override fun toastAdded() = Unit
        override fun toastExists() = Unit
        override fun openCard(noteId: Long) = Unit
        override fun failed(result: AnkiResult) { failures++ }
    }

    private fun TestScope.miner(
        host: MineHost,
        launcher: ((suspend () -> Unit, (Job) -> Unit) -> Boolean)? = null,
        onBusy: () -> Unit = {},
    ) = WordMiner(
        scope = CoroutineScope(StandardTestDispatcher(testScheduler)),
        main = StandardTestDispatcher(testScheduler),
        launcher = launcher,
        busy = false,
        onBusy = onBusy,
        host = host,
    )

    @Test
    fun `a refused job reverts the mark once`() = runTest {
        val host = FakeHost()
        var busy = 0
        miner(host, { _, _ -> false }, { busy++ }).mine("w1", "r", optimistic = true, forceOpen = false, crop = false) { null }
        host.marks shouldBe listOf(true, false)
        busy shouldBe 1
    }

    @Test
    fun `a failed write reverts the mark once and does not dismiss`() = runTest {
        val host = FakeHost()
        miner(host).mine("w2", "r", optimistic = true, forceOpen = false, crop = true) { it(); AnkiResult.Error("x") }
        testScheduler.advanceUntilIdle()
        host.marks shouldBe listOf(true, false)
        host.dismissed shouldBe 0
        host.failures shouldBe 1
    }

    @Test
    fun `success on the current frame dismisses`() = runTest {
        val host = FakeHost(current = true)
        miner(host).mine("w3", "r", optimistic = false, forceOpen = false, crop = true) { it(); AnkiResult.Success(1) }
        testScheduler.advanceUntilIdle()
        host.dismissed shouldBe 1
        host.marks shouldBe listOf(true)
    }

    @Test
    fun `success after the user moved on does not dismiss`() = runTest {
        val host = FakeHost(current = false)
        miner(host).mine("w4", "r", optimistic = false, forceOpen = false, crop = true) { it(); AnkiResult.Success(1) }
        testScheduler.advanceUntilIdle()
        host.dismissed shouldBe 0
    }

    @Test
    fun `undo before the job starts writes nothing`() = runTest {
        val host = FakeHost()
        var wrote = false
        var queued: (suspend () -> Unit)? = null
        miner(host, { block, _ -> queued = block; true }).mine("w5", "r", optimistic = true, forceOpen = false, crop = false) {
            if (it()) wrote = true
            AnkiResult.Success(1)
        }
        WordMine.undo(mockk(), WordMine.key("w5", "r"))
        queued!!.invoke()
        wrote shouldBe false
        host.marks shouldBe listOf(true, false)
    }
}
