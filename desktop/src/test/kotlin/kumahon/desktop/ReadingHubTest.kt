package kumahon.desktop

import chimahon.anilist.Boundary
import chimahon.anilist.Cadence
import chimahon.anilist.ReadingStore
import chimahon.anilist.Speed
import java.io.File
import java.net.InetAddress
import java.time.ZoneId
import kumahub.settings.QuickSettings
import kumahub.srs.FilePeerPrefs
import kumahub.srs.JdbcSqlDb
import kumahub.srs.PeerSync
import kumahub.srs.Srs
import kumahub.srs.hub.HubServer
import kumahub.srs.hub.HubStore
import org.json.JSONObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class ReadingHubTest {
    @TempDir lateinit var dir: File
    private val servers = mutableListOf<HubServer>()
    private val databases = mutableListOf<JdbcSqlDb>()
    private var now = 1797977200000L
    private val cadence = Cadence(Speed.WEEKLY, 3)
    private val id = 132029L

    @AfterEach fun close() {
        servers.forEach { it.stop() }
        databases.forEach { it.close() }
    }

    private fun hub(name: String): String {
        val store = HubStore(File(dir, "$name.json"), name, person = "me", app = "kumahon")
        for (who in listOf("pc", "tablet")) store.addPeer(who, "test-$who")
        val server = HubServer(store, 0, InetAddress.getByName("127.0.0.1"))
        servers.add(server)
        server.start()
        return "127.0.0.1:${server.localPort}"
    }

    private inner class Reader(val name: String, address: String) {
        val root = File(dir, name).apply { mkdirs() }
        val prefs = FilePeerPrefs(File(root, "peer.properties")).apply {
            put(PeerSync.HUB, address)
            put(PeerSync.PAIRED, "true")
            put(PeerSync.SECRET, "test-$name")
            put(PeerSync.DEVICE_NAME, name)
        }
        val desktop = if (name == "pc") DesktopSettings(root, { name }) { now } else null
        val reading = desktop?.reading ?: ReadingStore(File(root, "read1.json")) { now }
        val srs = Srs(JdbcSqlDb(File(root, "sync.db")).also { databases.add(it) }, name)
        fun out() = desktop?.part() ?: reading.outgoing(JSONObject())
        fun into(part: JSONObject?) {
            if (desktop != null) desktop.takePart(part) else reading.incoming(part)
        }
        val peer = PeerSync(prefs, { srs }, name, log = ::println,
            body = { it.put("settings", out()) }, answered = { into(it.optJSONObject("settings")) })
            .also { if (desktop == null) it.partsCache = File(root, "parts.json") }
        fun full() = assertTrue(peer.sync())
        fun quick() = assertTrue(QuickSettings.run(prefs, ::out, ::into, this))
        fun active() = reading.title(id).active(now)
    }

    @Test fun offlineReplaySwitchAndExpiry() {
        val first = hub("first")
        val pc = Reader("pc", first)
        val tab = Reader("tablet", first)
        pc.full()
        tab.full()
        pc.reading.mode(id, false)
        val pages = Pages(List(82) { "$it.jpg" }, { byteArrayOf(it.toByte()) })
        val a = pc.reading.pause(id, Boundary(25, 80, pages.proof(80)), cadence, ZoneId.of("Asia/Tokyo"))
        now += 5000
        tab.reading.mode(id, true)
        tab.reading.position(id, "Ch. 221 · p. 4")
        val b = tab.reading.pause(id, Boundary(26, chapter = "220"), cadence, ZoneId.of("America/New_York"))
        tab.quick()
        pc.full()
        tab.full()
        assertEquals(true, pc.reading.title(id).chapters)
        assertEquals("Ch. 221 · p. 4", pc.reading.title(id).position)
        assertEquals(listOf(a, b), tab.active())
        assertEquals(80, pages.allowedCount(25, tab.reading, tab.active()))
        assertEquals(0, pages.allowedCount(26, pc.reading, pc.active()))
        val old = tab.out()
        pc.reading.undo(id, b)
        pc.quick()
        tab.full()
        tab.into(old)
        assertEquals(listOf(a), tab.active())
        val second = hub("second")
        tab.prefs.put(PeerSync.HUB, second)
        pc.prefs.put(PeerSync.HUB, second)
        tab.full()
        pc.quick()
        assertEquals(listOf(a), pc.active())
        assertEquals(listOf(a), ReadingStore(File(tab.root, "read1.json")).title(id).active(now))
        now = a.until
        assertTrue(pc.active().isEmpty())
        assertTrue(tab.active().isEmpty())
    }

    @Test fun failedMergeRetriesOnBothPaths() {
        val hub = hub("retry")
        val pc = Reader("pc", hub)
        val tab = Reader("tablet", hub)
        pc.full()
        tab.full()
        tab.quick()
        val obstacle = File(tab.root, "read1.json.tmp")
        for (quick in listOf(false, true)) {
            pc.reading.mode(id, !quick)
            pc.full()
            val key = if (quick) QuickSettings.SINCE else PeerSync.SINCE
            val before = tab.prefs.get(key)
            assertTrue(obstacle.mkdir())
            assertFalse(if (quick) QuickSettings.run(tab.prefs, tab::out, tab::into, this) else tab.peer.sync())
            assertEquals(before, tab.prefs.get(key))
            assertTrue(obstacle.delete())
            if (quick) tab.quick() else tab.full()
            assertEquals(!quick, tab.reading.title(id).chapters)
        }
    }

    @Test fun localOnlyWhenOrderCannotBeProven() {
        val f = File(dir, "volume.rar").apply { writeText("original") }
        val names = listOf("a", "b", "c")
        fun pages(source: File) = Pages(names, { byteArrayOf(it.toByte()) }, "cut short: 3 pages", source = source)
        val storeFile = File(dir, "read1.json")
        val store = ReadingStore(storeFile) { now }
        val original = pages(f)
        val anchor = requireNotNull(original.localAnchor(2))
        assertNull(original.proof(2))
        val p = store.pause(id, Boundary(25, 2), cadence, anchor = anchor)
        val remote = ReadingStore(File(dir, "remote"))
        val part = store.outgoing(JSONObject())
        assertFalse(part.toString().contains(anchor))
        assertFalse(part.toString().contains("volume.rar"))
        remote.incoming(part)
        val restored = ReadingStore(storeFile)
        assertEquals(2, pages(f).allowedCount(25, restored, listOf(p)))
        assertEquals(0, pages(f).allowedCount(25, remote, listOf(p)))
        assertEquals(0, pages(f.copyTo(File(dir, "copy.rar"))).allowedCount(25, restored, listOf(p)))
        f.writeText("changed")
        assertEquals(0, original.allowedCount(25, restored, listOf(p)))
        assertEquals(0, pages(f).allowedCount(25, restored, listOf(p)))
    }
}
