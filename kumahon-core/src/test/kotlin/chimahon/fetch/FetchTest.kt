package chimahon.fetch

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class FetchTest {
    private val h = "c9e15763f722f23e98a29decdfae341b98d53056"

    @Test
    fun `status json waits for info then lists the files`() {
        TorrentStatus.parse("""{"peers":0,"seeds":0,"rate":0,"hasInfo":false,"cacheSize":0}""").ready shouldBe false
        val s = TorrentStatus.parse("""{"peers":4,"hasInfo":true,"files":[{"idx":0,"name":"a/Vol 01.cbz","size":10},{"idx":1,"name":"b.rar","size":20}]}""")
        s.ready shouldBe true
        s.peers shouldBe 4
        s.files.map { it.idx to it.name } shouldBe listOf(0 to "a/Vol 01.cbz", 1 to "b.rar")
        s.files[1].size shouldBe 20
    }

    private fun job(id: String) = FetchJob(id, 1, "T", "T", listOf(1), 1, "https://x", queuedAt = 1)

    @Test
    fun `queue survives a restart, running jobs start again`(@TempDir dir: File) {
        val f = File(dir, "q/fetch.json")
        val q = FetchQueue(f)
        q.add(job("a")); q.add(job("b"))
        q.next()!!.id shouldBe "a"
        val again = FetchQueue(f)
        again.jobs().map { it.id to it.state } shouldBe listOf("a" to FetchJob.State.QUEUED, "b" to FetchJob.State.QUEUED)
        File(dir, "q").listFiles()!!.map { it.name } shouldBe listOf("fetch.json")
    }

    @Test
    fun `three failures need attention, a retry starts over`(@TempDir dir: File) {
        var t = 0L
        val q = FetchQueue(File(dir, "fetch.json")) { t }
        q.add(job("a"))
        repeat(2) {
            q.next()
            q.fail("a", "dead link")
            q.jobs().single().state shouldBe FetchJob.State.QUEUED
            q.next() shouldBe null
            t += FetchQueue.BACKOFF_MS * 3
        }
        q.next()
        q.fail("a", "dead link", missing = listOf(1))
        q.jobs().single().state shouldBe FetchJob.State.FAILED
        q.jobs().single().error shouldBe "Needs attention: dead link"
        q.next() shouldBe null
        q.retry("a")
        q.next()!!.attempts shouldBe 0
    }

    @Test
    fun `plan queues a pack once and keeps the other sources as fallbacks`() {
        val a = eu.kanade.tachiyomi.data.coverage.Coverage(1, "A", eu.kanade.tachiyomi.data.coverage.Coverage.State.FOUND, volumes = mapOf(1 to "p", 2 to "p", 3 to "s3"))
        val b = eu.kanade.tachiyomi.data.coverage.Coverage(2, "B", eu.kanade.tachiyomi.data.coverage.Coverage.State.FOUND, volumes = mapOf(2 to "q"))
        val specs = FetchPlan.plan(listOf(2, 3, 4), listOf(a, b))
        specs.map { it.link to it.volumes } shouldBe listOf("p" to listOf(1, 2), "s3" to listOf(3))
        specs[0].fallbacks.map { it.source to it.url } shouldBe listOf(2L to "q")
    }

    @Test
    fun `a corrupt queue file is kept aside, not wiped`(@TempDir dir: File) {
        val f = File(dir, "fetch.json")
        f.writeText("{not json")
        FetchQueue(f) { 7 }.jobs() shouldBe emptyList()
        File(dir, "fetch.json.bad-7").readText() shouldBe "{not json"
    }

    @Test
    fun `an unreadable queue file is never written over`(@TempDir dir: File) {
        val f = File(dir, "fetch.json")
        f.mkdirs()
        val q = FetchQueue(f)
        q.jobs() shouldBe emptyList()
        q.add(job("a"))
        f.isDirectory shouldBe true
        q.jobs().size shouldBe 1
    }

    @Test
    fun `cancel removes a waiting job at once but never a running one`(@TempDir dir: File) {
        val q = FetchQueue(File(dir, "fetch.json"))
        q.add(job("a")); q.add(job("b"))
        q.next()
        q.removeIfNotRunning("a") shouldBe false
        q.removeIfNotRunning("b") shouldBe true
        q.removeIfNotRunning("zzz") shouldBe false
        q.jobs().map { it.id } shouldBe listOf("a")
    }

    @Test
    fun `a stalled job goes back to queued and waits`(@TempDir dir: File) {
        var t = 0L
        val q = FetchQueue(File(dir, "fetch.json")) { t }
        q.add(job("a"))
        q.next()
        q.stall("a")
        q.jobs().single().state shouldBe FetchJob.State.QUEUED
        q.next() shouldBe null
        t = FetchQueue.BACKOFF_MS
        q.next()!!.id shouldBe "a"
    }

    @Test
    fun `a done job lasts a day after it finished, not after it was queued`(@TempDir dir: File) {
        var t = 1_000L
        val f = File(dir, "fetch.json")
        val q = FetchQueue(f) { t }
        q.add(FetchJob("a", 1, "T", "T", listOf(1), 1, "x", queuedAt = 0))
        q.next()
        t = FetchQueue.DAY_MS + 500
        q.done("a", listOf(1), 1)
        FetchQueue(f) { t + 1000 }.jobs().size shouldBe 1
        FetchQueue(f) { t + FetchQueue.DAY_MS + 1 }.jobs().size shouldBe 0
    }

    @Test
    fun `auto-fetch takes a link that holds only the wanted volume`() {
        val a = eu.kanade.tachiyomi.data.coverage.Coverage(1, "A", eu.kanade.tachiyomi.data.coverage.Coverage.State.FOUND, volumes = mapOf(5 to "pack", 6 to "pack"))
        val b = eu.kanade.tachiyomi.data.coverage.Coverage(2, "B", eu.kanade.tachiyomi.data.coverage.Coverage.State.FOUND, volumes = mapOf(5 to "one"))
        FetchPlan.single(5, listOf(a)) shouldBe null
        val spec = FetchPlan.single(5, listOf(a, b))!!
        spec.link shouldBe "one"
        spec.volumes shouldBe listOf(5)
        spec.fallbacks.size shouldBe 0
        FetchPlan.forVolume(5, listOf(a))!!.volumes shouldBe listOf(5, 6)
    }
}
