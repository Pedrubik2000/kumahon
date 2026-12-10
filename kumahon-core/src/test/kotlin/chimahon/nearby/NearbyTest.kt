package chimahon.nearby

import kumahub.srs.PeerSync
import kumahub.srs.hub.HubServer
import kumahub.srs.hub.HubStore
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.InetAddress
import java.util.zip.ZipFile

class NearbyTest {
    @TempDir lateinit var dir: File
    private val servers = mutableListOf<HubServer>()
    @AfterEach fun stopAll() { servers.forEach { it.stop() } }

    private fun server(name: String) = HubServer(HubStore(File(dir, "$name.json"), name, person = "me", app = "kumahon"), 0, InetAddress.getLoopbackAddress())
        .also { it.start(); servers += it }

    private fun HubServer.at() = "127.0.0.1:$localPort"

    private val number = Regex("""\d+""")

    private fun library(root: File, allowed: (String) -> Boolean = { true }): NearbyLibrary {
        val series = File(root, "Series")
        val chars = File(root, "chars/series-1")
        return NearbyLibrary(
            titleDir = { if (it == 42L) series else null },
            volumeNumber = { _, name -> number.find(name)?.value?.toInt() },
            chardict = { if (it == 42L && chars.isDirectory) "Series" to chars else null },
            chardictOf = { if (it == "Series") chars else null },
            cache = File(root, "cache"),
            allowed = allowed,
        )
    }

    private fun lend(): Pair<File, ByteArray> {
        val root = File(dir, "lender")
        val series = File(root, "Series").apply { mkdirs() }
        val data = ByteArray(400_000) { (it % 247).toByte() }
        File(series, "Vol. 01.cbz").writeBytes(data)
        File(series, "Vol. 01.cbz.ocr.json").writeText("{\"pages\":{}}")
        File(series, "Vol. 02.cbz.part").writeBytes(ByteArray(10))
        File(series, "Vol. 03.zip").writeBytes(ByteArray(50) { 3 })
        File(series, "Vol. 04").apply { mkdirs(); File(this, "001.jpg").writeBytes(ByteArray(100) { 1 }); File(this, "002.jpg").writeBytes(ByteArray(80) { 2 }); File(this, ".ocr_cache.json").writeText("{}") }
        File(root, "chars/series-1").apply { mkdirs(); File(this, "terms.bin").writeBytes(ByteArray(300) { 7 }) }
        return root to data
    }

    @Test fun haveAnswersFromAFolder() {
        val (root, data) = lend()
        val lib = library(root)
        val one = NearbyRoutes.have(lib, mapOf("anilist" to "42", "vol" to "1"))
        assertTrue(one.getBoolean("has")); assertEquals(data.size.toLong(), one.getLong("size")); assertEquals("Vol. 01.cbz", one.getString("name"))
        assertTrue(one.getBoolean("ocr")); assertTrue(one.getBoolean("chardict")); assertEquals("Series", one.getString("work"))
        assertFalse(NearbyRoutes.have(lib, mapOf("anilist" to "42", "vol" to "2")).getBoolean("has"))
        assertFalse(NearbyRoutes.have(lib, mapOf("anilist" to "7", "vol" to "1")).getBoolean("has"))
        assertFalse(NearbyRoutes.have(lib, mapOf("anilist" to "x", "vol" to "1")).getBoolean("has"))
        val zip = NearbyRoutes.have(lib, mapOf("anilist" to "42", "vol" to "3"))
        assertEquals("Vol. 03.cbz", zip.getString("name")); assertFalse(zip.getBoolean("ocr"))
        val folder = NearbyRoutes.have(lib, mapOf("anilist" to "42", "vol" to "4"))
        assertEquals("Vol. 04.cbz", folder.getString("name")); assertTrue(folder.getBoolean("ocr"))
        ZipFile(NearbyRoutes.volume(lib, mapOf("anilist" to "42", "vol" to "4"))!!.file).use { z -> assertEquals(listOf("001.jpg", "002.jpg"), z.entries().toList().map { it.name }) }
        assertEquals(folder.getLong("size"), NearbyRoutes.have(lib, mapOf("anilist" to "42", "vol" to "4")).getLong("size"))
    }

    @Test fun twoDevicesPairThenHaveAndResumeAVolume() {
        val (root, data) = lend()
        val lender = server("Tablet").also { NearbyRoutes.install(it, library(root)) }
        val borrower = server("PC")
        val secret = PeerSync.newSecret()
        assertTrue(PeerSync.pairPeer(lender.at(), borrower.store, secret) is PeerSync.PairState.Waiting)
        lender.allow("PC")
        assertEquals(PeerSync.PairState.Paired("Tablet"), PeerSync.pairPeer(lender.at(), borrower.store, secret))

        val client = NearbyClient(borrower.store)
        val have = client.have(lender.at(), "Tablet", 42, 1)!!
        assertEquals(data.size.toLong(), have.size); assertTrue(have.ocr); assertEquals("Series", have.work)
        assertNull(client.have(lender.at(), "Tablet", 42, 2))
        assertNull(client.have(lender.at(), "Tablet", 99, 1))

        val part = File(dir, "x.part").apply { writeBytes(data.copyOfRange(0, 123_456)) }
        assertTrue(client.fetch(lender.at(), "Tablet", "/vol?anilist=42&vol=1", part, have.size))
        assertArrayEquals(data, part.readBytes())
        assertTrue(client.fetch(lender.at(), "Tablet", "/vol?anilist=42&vol=1", part, have.size))

        val bad = File(dir, "bad.part").apply { writeBytes(ByteArray(data.size + 5)) }
        assertTrue(client.fetch(lender.at(), "Tablet", "/vol?anilist=42&vol=1", bad, have.size))
        assertArrayEquals(data, bad.readBytes())

        assertEquals("{\"pages\":{}}", client.text(lender.at(), "Tablet", "/ocr?anilist=42&vol=1"))
        assertNull(client.text(lender.at(), "Tablet", "/ocr?anilist=42&vol=3"))
        val cd = File(dir, "cd.part")
        assertTrue(client.fetch(lender.at(), "Tablet", "/chardict?work=Series", cd, 0))
        ZipFile(cd).use { z -> assertEquals(listOf("terms.bin"), z.entries().toList().map { it.name }) }
        assertEquals(404, PeerSync.open(lender.at(), "/chardict?work=Nope", "PC", borrower.store.secretOf("Tablet")!!).responseCode)
    }

    @Test fun anUnpairedOrDisallowedDeviceGetsNothing() {
        val (root, _) = lend()
        var allowed = true
        val lender = server("Tablet").also { NearbyRoutes.install(it, library(root) { allowed }) }
        lender.store.addPeer("PC", "s1")
        assertEquals(200, PeerSync.open(lender.at(), "/have?anilist=42&vol=1", "PC", "s1").responseCode)
        assertEquals(403, PeerSync.open(lender.at(), "/have?anilist=42&vol=1", "Stranger", "s1").responseCode)
        allowed = false
        assertEquals(403, PeerSync.open(lender.at(), "/have?anilist=42&vol=1", "PC", "s1").responseCode)
        allowed = true
        assertEquals(setOf("PC"), lender.store.peers())
        lender.store.removePeer("PC")
        assertEquals(403, PeerSync.open(lender.at(), "/have?anilist=42&vol=1", "PC", "s1").responseCode)
        assertTrue(lender.store.peers().isEmpty())
    }

    @Test fun nearbyIsFirstByDefaultAndWhereTheOrderPutsIt() {
        val n = NearbyOrder.NEARBY
        assertEquals(listOf(n, 5L, 6L), NearbyOrder.merge(emptyList(), listOf(5, 6)))
        assertEquals(listOf(5L, n, 6L), NearbyOrder.merge(listOf(5, n, 6), listOf(5, 6)))
        assertEquals(listOf(5L, 6L, n), NearbyOrder.merge(listOf(5, 6, n), listOf(5, 6)))
        assertEquals(listOf(5L, n, 6L), NearbyOrder.merge(listOf(5, n), listOf(5, 6)))
        assertTrue(NearbyOrder.triedFirst(emptyList(), emptySet(), 5))
        assertTrue(NearbyOrder.triedFirst(listOf(n, 5), emptySet(), 5))
        assertFalse(NearbyOrder.triedFirst(listOf(5, n), emptySet(), 5))
        assertFalse(NearbyOrder.triedFirst(emptyList(), setOf(n), 5))
    }

    @Test fun resumeMath() {
        assertEquals(0L, NearbyOrder.resumeFrom(0, 100))
        assertEquals(40L, NearbyOrder.resumeFrom(40, 100))
        assertNull(NearbyOrder.resumeFrom(100, 100))
        assertEquals(0L, NearbyOrder.resumeFrom(101, 100))
        assertEquals(0L, NearbyOrder.resumeFrom(5, 0))
    }
}

class NearbyTransfersTest {
    @TempDir lateinit var dir: File

    @Test fun keepsTheLastTwentyAndSurvivesARestart() {
        val f = File(dir, "t.json")
        val t = NearbyTransfers(f)
        repeat(25) { val id = t.begin("S", it, "Pixel", true, 100, now = 1000L + it); t.progress(id, 50); t.end(id, true, now = 2000L + it) }
        assertEquals(20, t.recent().size)
        assertEquals(24, t.recent().first().vol)
        assertEquals(listOf(24, 23), NearbyTransfers(f).recent(2).map { it.vol })
        assertEquals(100L, NearbyTransfers(f).recent(1).first().bytes)
    }

    @Test fun aRunningOneShowsProgressAndAFailedOneVanishes() {
        val t = NearbyTransfers(File(dir, "t.json"))
        val a = t.begin("S", 1, "PC", true, 148, now = 5)
        t.progress(a, 61)
        assertEquals(61L, t.recent().first().bytes); assertTrue(t.recent().first().running)
        t.end(a, false)
        assertTrue(t.recent().isEmpty())
        assertTrue(NearbyTransfers(File(dir, "t.json")).recent().isEmpty())
    }

    @Test fun agoReadsInMinutesHoursDays() {
        assertEquals("just now", NearbyTransfers.ago(0, 30_000))
        assertEquals("2 min ago", NearbyTransfers.ago(0, 130_000))
        assertEquals("3 h ago", NearbyTransfers.ago(0, 3 * 3_600_000L + 5))
        assertEquals("2 d ago", NearbyTransfers.ago(0, 2 * 86_400_000L + 5))
    }
}
