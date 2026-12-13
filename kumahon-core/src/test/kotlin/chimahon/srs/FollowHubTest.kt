package chimahon.srs

import kumahub.srs.JdbcSqlDb
import kumahub.srs.PeerPrefs
import kumahub.srs.PeerSync
import kumahub.srs.Srs
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class FollowHubTest {
    @TempDir lateinit var dir: File
    private val open = mutableListOf<JdbcSqlDb>()

    @AfterEach fun close() { open.forEach { it.close() } }

    private val prefs = object : PeerPrefs {
        val m = HashMap<String, String>()
        override fun get(k: String) = m[k]
        override fun put(k: String, v: String?) { if (v == null) m.remove(k) else m[k] = v }
    }

    private val peer by lazy { PeerSync(prefs, { Srs(JdbcSqlDb(File(dir, "s.db")).also { open += it }, "tab") }, "TEST") }

    @Test
    fun followsKumapiesMainHubAndRegistersOnlyWhenItChanges() {
        val asked = mutableListOf<String>()
        var main: String? = null
        val hub = { main?.let { FollowHub.Main(it, "kumapie") } }
        val sibling = { s: String -> asked += s; FollowHub.Sibling("Tab kumahon", "PC") }

        assertFalse(FollowHub.follow(peer, prefs, hub, sibling))
        assertTrue(asked.isEmpty())

        main = "192.168.0.10:47823"
        assertTrue(FollowHub.follow(peer, prefs, hub, sibling))
        assertEquals(1, asked.size)
        assertEquals(main, peer.hub())
        assertTrue(peer.paired())
        assertEquals(asked[0], prefs.get(PeerSync.SECRET))
        assertEquals("Tab kumahon", peer.deviceName())
        assertEquals("kumapie", peer.hubApp())

        assertTrue(FollowHub.follow(peer, prefs, hub, sibling))
        assertEquals(1, asked.size)

        assertTrue(FollowHub.follow(peer, prefs, { null }, sibling))
        assertEquals(1, asked.size)

        prefs.put(PeerSync.SINCE, "{}")
        main = "192.168.0.20:47823"
        assertTrue(FollowHub.follow(peer, prefs, hub, sibling))
        assertEquals(2, asked.size)
        assertEquals(main, peer.hub())
        assertEquals(null, prefs.get(PeerSync.SINCE))

        assertFalse(FollowHub.follow(peer, prefs, { FollowHub.Main("192.168.0.30:47823", null) }, { null }))
        assertEquals(main, peer.hub())
    }

    @Test
    fun withoutKumapieAHandMadePairingStillSyncs() {
        prefs.put(PeerSync.PAIRED, "true")
        prefs.put(PeerSync.HUB, "192.168.0.10:47823")
        assertTrue(FollowHub.follow(peer, prefs, { null }) { null })
        prefs.put(FollowHub.FOLLOWED, "192.168.0.99:47823")
        assertFalse(FollowHub.follow(peer, prefs, { null }) { null })
    }
}
