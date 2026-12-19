package chimahon.nearby

import kumahub.srs.PeerSync
import kumahub.srs.hub.HubServer
import kumahub.srs.hub.HubStore
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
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

    private fun library(root: File): NearbyLibrary {
        val series = File(root, "Series")
        val chars = File(root, "chars/series-1")
        return NearbyLibrary(
            titleDir = { if (it == 42L) FileNode(series) else null },
            volumeNumber = { _, name -> number.find(name)?.value?.toInt() },
            chardict = { if (it == 42L && chars.isDirectory) "Series" to chars else null },
            chardictOf = { if (it == "Series") chars else null },
            cache = File(root, "cache"),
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

    private fun q(vol: Int) = mapOf("anilist" to "42", "vol" to "$vol")

    @Test fun haveAnswersFromAFolderWithoutZipping() {
        val (root, data) = lend()
        val lib = library(root)
        val one = NearbyRoutes.have(lib, q(1))
        assertTrue(one.getBoolean("has")); assertEquals(data.size.toLong(), one.getLong("size")); assertEquals("Vol. 01.cbz", one.getString("name"))
        assertTrue(one.getBoolean("ocr")); assertTrue(one.getBoolean("chardict")); assertEquals("Series", one.getString("work")); assertTrue(one.getString("tag").isNotEmpty())
        assertFalse(NearbyRoutes.have(lib, q(2)).getBoolean("has"))
        assertFalse(NearbyRoutes.have(lib, mapOf("anilist" to "7", "vol" to "1")).getBoolean("has"))
        assertFalse(NearbyRoutes.have(lib, mapOf("anilist" to "x", "vol" to "1")).getBoolean("has"))
        val zip = NearbyRoutes.have(lib, q(3))
        assertEquals("Vol. 03.cbz", zip.getString("name")); assertFalse(zip.getBoolean("ocr"))
        val folder = NearbyRoutes.have(lib, q(4))
        assertEquals("Vol. 04.cbz", folder.getString("name")); assertTrue(folder.getBoolean("ocr")); assertEquals(180L, folder.getLong("size"))
        assertFalse(File(root, "cache").exists())
        assertEquals(folder.getString("tag"), NearbyRoutes.have(lib, q(4)).getString("tag"))
        File(root, "Series/Vol. 04/003.jpg").writeBytes(ByteArray(5))
        assertNotEquals(folder.getString("tag"), NearbyRoutes.have(lib, q(4)).getString("tag"))
    }

    @Test fun aFolderIsZippedInThePageOrderOfTheReader() {
        val root = File(dir, "lender2")
        val series = File(root, "Series").apply { mkdirs() }
        File(series, "Vol. 01").apply { mkdirs(); listOf("10.jpg", "2.jpg", "1.jpg", "Cover.jpg").forEach { File(this, it).writeBytes(ByteArray(3)) } }
        val lib = library(root)
        val l = NearbyRoutes.locate(lib, q(1))!!
        ZipFile(NearbyRoutes.fileOf(lib, 42, 1, l)).use { z -> assertEquals(listOf("1.jpg", "2.jpg", "10.jpg", "Cover.jpg"), z.entries().toList().map { it.name }) }
    }

    @Test fun onlyTwoVolumeZipsAreKeptAndEachVolumeKeepsItsLatest() {
        val root = File(dir, "lender3")
        val series = File(root, "Series").apply { mkdirs() }
        (1..4).forEach { v -> File(series, "Vol. 0$v").apply { mkdirs(); File(this, "1.jpg").writeBytes(ByteArray(v)) } }
        val lib = library(root)
        NearbyRoutes.graceMs = 0
        (1..4).forEach { v -> NearbyRoutes.fileOf(lib, 42, v, NearbyRoutes.locate(lib, q(v))!!); Thread.sleep(15) }
        assertEquals(2, File(root, "cache").listFiles { f -> f.name.endsWith(".zip") }!!.size)
        File(series, "Vol. 04/2.jpg").writeBytes(ByteArray(9))
        NearbyRoutes.fileOf(lib, 42, 4, NearbyRoutes.locate(lib, q(4))!!)
        assertEquals(2, File(root, "cache").listFiles { f -> f.name.endsWith(".zip") }!!.size)
        assertEquals(1, File(root, "cache").listFiles { f -> f.name.startsWith("vol-42-4-") }!!.size)
        NearbyRoutes.graceMs = 5 * 60_000L
    }

    @Test fun aZipJustHandedOutIsNotDeletedByAnotherRequest() {
        val root = File(dir, "lender4")
        val series = File(root, "Series").apply { mkdirs() }
        (1..4).forEach { v -> File(series, "Vol. 0$v").apply { mkdirs(); File(this, "1.jpg").writeBytes(ByteArray(v)) } }
        val lib = library(root)
        val first = NearbyRoutes.fileOf(lib, 42, 1, NearbyRoutes.locate(lib, q(1))!!)
        (2..4).forEach { v -> NearbyRoutes.fileOf(lib, 42, v, NearbyRoutes.locate(lib, q(v))!!) }
        assertTrue(first.isFile)
        File(series, "Vol. 01/2.jpg").writeBytes(ByteArray(9))
        NearbyRoutes.fileOf(lib, 42, 1, NearbyRoutes.locate(lib, q(1))!!)
        assertTrue(first.isFile)
    }

    @Test fun theStoreOutlivesTheServer() {
        val s = server("Tablet")
        s.store.addPeer("PC", "s1")
        s.stop()
        assertEquals(setOf("PC"), s.store.peers())
        val again = HubServer(s.store, 0, InetAddress.getLoopbackAddress()).also { it.route("/have") { HubServer.Reply(200, ByteArray(0)) }; it.start(); servers += it }
        assertEquals(403, PeerSync.open(again.at(), "/have?anilist=42&vol=1", "PC", "wrong").responseCode)
    }

    @Test fun anAnswerThatDoesNotReadIsNotHere() {
        val bad = server("Tablet").also { it.route("/have") { HubServer.Reply(200, "not json".toByteArray()) } }
        val borrower = server("PC")
        pair(bad, borrower)
        assertNull(NearbyClient(borrower.store).have(bad.at(), "Tablet", 42, 1))
    }

    private fun pair(lender: HubServer, borrower: HubServer, secret: String = PeerSync.newSecret()) {
        assertTrue(PeerSync.pairPeer(lender.at(), borrower.store, secret) is PeerSync.PairState.Waiting)
        lender.allow(borrower.store.hubName)
        assertEquals(PeerSync.PairState.Paired(lender.store.hubName), PeerSync.pairPeer(lender.at(), borrower.store, secret))
    }

    @Test fun twoDevicesPairThenHaveAndResumeAVolume() {
        val (root, data) = lend()
        val lender = server("Tablet").also { NearbyRoutes.install(it, library(root)) }
        val borrower = server("PC")
        pair(lender, borrower)

        val client = NearbyClient(borrower.store)
        val have = client.have(lender.at(), "Tablet", 42, 1)!!
        assertEquals(data.size.toLong(), have.size); assertTrue(have.ocr); assertEquals("Series", have.work)
        assertNull(client.have(lender.at(), "Tablet", 42, 2))
        assertNull(client.have(lender.at(), "Tablet", 99, 1))

        val part = File(dir, "x.part").apply { writeBytes(data.copyOfRange(0, 123_456)) }
        var seen = 0L
        assertTrue(client.fetch(lender.at(), "Tablet", "/vol?anilist=42&vol=1", part) { bytes, total -> seen = total; assertTrue(bytes <= total) })
        assertEquals(data.size.toLong(), seen)
        assertArrayEquals(data, part.readBytes())
        assertTrue(client.fetch(lender.at(), "Tablet", "/vol?anilist=42&vol=1", part))
        assertArrayEquals(data, part.readBytes())

        val longer = File(dir, "bad.part").apply { writeBytes(ByteArray(data.size + 5)) }
        assertTrue(client.fetch(lender.at(), "Tablet", "/vol?anilist=42&vol=1", longer))
        assertArrayEquals(data, longer.readBytes())

        assertEquals("{\"pages\":{}}", client.text(lender.at(), "Tablet", "/ocr?anilist=42&vol=1"))
        assertNull(client.text(lender.at(), "Tablet", "/ocr?anilist=42&vol=3"))
        val cd = File(dir, "cd.part")
        assertTrue(client.fetch(lender.at(), "Tablet", "/chardict?work=Series", cd))
        ZipFile(cd).use { z -> assertEquals(listOf("terms.bin"), z.entries().toList().map { it.name }) }
        assertEquals(404, PeerSync.open(lender.at(), "/chardict?work=Nope", "PC", borrower.store.secretOf("Tablet")!!).responseCode)

        val folder = File(dir, "f.part")
        val fh = client.have(lender.at(), "Tablet", 42, 4)!!
        assertTrue(client.fetch(lender.at(), "Tablet", "/vol?anilist=42&vol=4", folder))
        assertTrue(NearbyOrder.readableZip(folder)); assertNotNull(fh.tag)
    }

    @Test fun aCutZipIsNotReadable() {
        val (root, _) = lend()
        val lib = library(root)
        val zip = NearbyRoutes.fileOf(lib, 42, 4, NearbyRoutes.locate(lib, q(4))!!)
        assertTrue(NearbyOrder.readableZip(zip))
        val cut = File(dir, "cut.cbz").apply { writeBytes(zip.readBytes().copyOf(zip.length().toInt() / 2)) }
        assertFalse(NearbyOrder.readableZip(cut))
        assertFalse(NearbyOrder.readableZip(File(dir, "missing.cbz")))
        val empty = File(dir, "empty.cbz").also { java.util.zip.ZipOutputStream(it.outputStream()).close() }
        assertEquals(22L, empty.length())
        assertFalse(NearbyOrder.readableZip(empty))
    }

    private class Mem(override val name: String, val bytes: ByteArray? = null, val kids: List<Mem> = emptyList(), override val lastModified: Long = 1L) : LendNode {
        var opened = 0
        override val isDirectory get() = bytes == null
        override val length get() = bytes?.size?.toLong() ?: 0L
        override fun children(): List<LendNode> = kids
        override fun open(): java.io.InputStream { opened++; return bytes!!.inputStream() }
    }

    private fun memLibrary(series: Mem, cache: File) = NearbyLibrary(
        titleDir = { if (it == 42L) series else null },
        volumeNumber = { _, name -> number.find(name)?.value?.toInt() },
        chardict = { null },
        chardictOf = { null },
        cache = cache,
    )

    @Test fun aDocumentTreeIsListedAndZippedWithoutFiles() {
        val p1 = ByteArray(300) { 1 }
        val p2 = ByteArray(200) { 2 }
        val p10 = ByteArray(100) { 3 }
        val vol1 = Mem("第01巻", kids = listOf(Mem("10.jpg", p10), Mem("2.jpg", p2), Mem("1.jpg", p1), Mem(".ocr_cache.json", "{}".toByteArray()), Mem(".nomedia", ByteArray(0))))
        val rar = Mem("第02巻.rar", ByteArray(5000) { (it % 7).toByte() })
        val cbz = Mem("第03巻.cbz", ByteArray(4000) { 9 })
        val ocr = Mem("第03巻.cbz.ocr.json", "{\"pages\":{}}".toByteArray())
        val series = Mem("Tower Dungeon", kids = listOf(rar, vol1, cbz, ocr, Mem("cover.jpg", ByteArray(10)), Mem("第04巻", kids = emptyList())))
        val lib = memLibrary(series, File(dir, "memcache"))

        val one = NearbyRoutes.locate(lib, q(1))!!
        assertEquals("第01巻.cbz", one.name); assertEquals(600L, one.size); assertNotNull(one.ocr)
        assertEquals(listOf("1.jpg", "2.jpg", "10.jpg"), one.pages.map { it.path })
        ZipFile(NearbyRoutes.fileOf(lib, 42, 1, one)).use { z ->
            assertEquals(listOf("1.jpg", "2.jpg", "10.jpg"), z.entries().toList().map { it.name })
            assertArrayEquals(p2, z.getInputStream(z.getEntry("2.jpg")).readBytes())
        }
        assertEquals(one.tag, NearbyRoutes.locate(lib, q(1))!!.tag)

        val two = NearbyRoutes.locate(lib, q(2))!!
        assertEquals("第02巻.rar", two.name); assertEquals(5000L, two.size); assertNull(two.ocr)
        assertArrayEquals(rar.bytes, NearbyRoutes.fileOf(lib, 42, 2, two).readBytes())
        NearbyRoutes.fileOf(lib, 42, 2, NearbyRoutes.locate(lib, q(2))!!)
        assertEquals(1, rar.opened)

        val three = NearbyRoutes.locate(lib, q(3))!!
        assertEquals(ocr, three.ocr)
        assertNull(NearbyRoutes.locate(lib, q(4)))
        assertFalse(NearbyRoutes.have(lib, q(4)).getBoolean("has"))
    }

    @Test fun twoDevicesLendFromADocumentTree() {
        val pages = (1..3).map { i -> Mem("$i.jpg", ByteArray(1000 * i) { i.toByte() }) }
        val series = Mem("Series", kids = listOf(Mem("Vol. 01", kids = pages)))
        val lender = server("Tablet").also { NearbyRoutes.install(it, memLibrary(series, File(dir, "lendcache"))) }
        val borrower = server("PC")
        pair(lender, borrower)
        val client = NearbyClient(borrower.store)
        val have = client.have(lender.at(), "Tablet", 42, 1)!!
        assertEquals(6000L, have.size)
        val part = File(dir, "tree.part")
        assertTrue(client.fetch(lender.at(), "Tablet", "/vol?anilist=42&vol=1", part))
        assertTrue(NearbyOrder.readableZip(part))
        ZipFile(part).use { z -> assertArrayEquals(pages[2].bytes, z.getInputStream(z.getEntry("3.jpg")).readBytes()) }
    }

    @Test fun aFolderWithNoPagesItCanReadIsNotOffered() {
        val (root, _) = lend()
        File(root, "Series/Vol. 05").mkdirs()
        val lib = library(root)
        assertNull(NearbyRoutes.locate(lib, q(5)))
        assertFalse(NearbyRoutes.have(lib, q(5)).getBoolean("has"))
        assertTrue(NearbyRoutes.have(lib, q(4)).getBoolean("has"))
    }

    @Test fun aPartNameFollowsTheSenderAndTheTag() {
        val a = NearbyOrder.partName("Tablet", "t1", 42, 1)
        assertEquals(a, NearbyOrder.partName("Tablet", "t1", 42, 1))
        assertNotEquals(a, NearbyOrder.partName("Tablet", "t2", 42, 1))
        assertNotEquals(a, NearbyOrder.partName("Pixel", "t1", 42, 1))
        assertNotEquals(a, NearbyOrder.partName("Tablet", "t1", 42, 2))
    }

    @Test fun rePairingAfterAOneSidedUnpairWorksBothWays() {
        val (root, _) = lend()
        val lenderLib = library(root)
        val lender = server("Tablet").also { NearbyRoutes.install(it, lenderLib) }
        val borrower = server("PC").also { NearbyRoutes.install(it, lenderLib) }
        pair(lender, borrower)
        assertNotNull(NearbyClient(borrower.store).have(lender.at(), "Tablet", 42, 1))
        assertNotNull(NearbyClient(lender.store).have(borrower.at(), "PC", 42, 1))

        borrower.store.removePeer("Tablet")
        assertNull(NearbyClient(borrower.store).have(lender.at(), "Tablet", 42, 1))
        pair(lender, borrower)

        assertNotNull(NearbyClient(borrower.store).have(lender.at(), "Tablet", 42, 1))
        assertNotNull(NearbyClient(lender.store).have(borrower.at(), "PC", 42, 1))
    }

    @Test fun aBrokenPairingIsReportedNotSilent() {
        val (root, _) = lend()
        val lender = server("Tablet").also { NearbyRoutes.install(it, library(root)) }
        val borrower = server("PC")
        pair(lender, borrower)
        lender.store.removePeer("PC")
        val refused = mutableListOf<String>()
        assertNull(NearbyClient(borrower.store, refused = { refused += it }).have(lender.at(), "Tablet", 42, 1))
        assertEquals(listOf("Tablet"), refused)
    }

    @Test fun aSignedAnswerAfterARefusalReportsThePairingWorks() {
        val (root, _) = lend()
        val lender = server("Tablet").also { NearbyRoutes.install(it, library(root)) }
        val borrower = server("PC")
        val secret = PeerSync.newSecret()
        borrower.store.addPeer("Tablet", secret)
        val refused = mutableListOf<String>()
        val answered = mutableListOf<String>()
        val client = NearbyClient(borrower.store, refused = { refused += it }, answered = { answered += it })
        assertNull(client.have(lender.at(), "Tablet", 42, 1))
        assertEquals(listOf("Tablet"), refused)
        assertEquals(emptyList<String>(), answered)
        lender.store.addPeer("PC", secret)
        assertNotNull(client.have(lender.at(), "Tablet", 42, 1))
        assertNull(client.have(lender.at(), "Tablet", 42, 2))
        assertEquals(listOf("Tablet", "Tablet"), answered)
    }

    @Test fun anUnpairedDeviceGetsNothing() {
        val (root, _) = lend()
        val lender = server("Tablet").also { NearbyRoutes.install(it, library(root)) }
        lender.store.addPeer("PC", "s1")
        assertEquals(200, PeerSync.open(lender.at(), "/have?anilist=42&vol=1", "PC", "s1").responseCode)
        assertEquals(403, PeerSync.open(lender.at(), "/have?anilist=42&vol=1", "Stranger", "s1").responseCode)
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

    @Test fun minutesAgoCountsWholeMinutesAndNeverGoesNegative() {
        assertEquals(0L, NearbyTransfers.minutesAgo(0, 30_000))
        assertEquals(2L, NearbyTransfers.minutesAgo(0, 130_000))
        assertEquals(0L, NearbyTransfers.minutesAgo(500, 100))
    }
}
