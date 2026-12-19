package chimahon.nearby

import kumahub.srs.NearbyPeers
import kumahub.srs.hub.HubStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class NearbyFromHubTest {
    @TempDir lateinit var dir: File

    private fun store() = HubStore(File(dir, "nearby.json"), "Pixel 8a", person = "me", app = "kumahon")

    private val tab = NearbyPeers.Peer("Galaxy Tab", "s".repeat(64))

    @Test fun `a device from the hub becomes a peer marked via hub`() {
        val s = store()
        assertEquals(setOf("Galaxy Tab"), NearbyFromHub.apply(s, listOf(tab), emptySet(), emptySet()))
        assertEquals(tab.secret, s.secretOf("Galaxy Tab"))
    }

    @Test fun `a new secret from the hub replaces the old one`() {
        val s = store()
        NearbyFromHub.apply(s, listOf(tab), emptySet(), emptySet())
        NearbyFromHub.apply(s, listOf(tab.copy(secret = "t".repeat(64))), setOf("Galaxy Tab"), emptySet())
        assertEquals("t".repeat(64), s.secretOf("Galaxy Tab"))
    }

    @Test fun `a device the hub no longer lists is dropped`() {
        val s = store()
        NearbyFromHub.apply(s, listOf(tab), emptySet(), emptySet())
        assertEquals(emptySet<String>(), NearbyFromHub.apply(s, emptyList(), setOf("Galaxy Tab"), emptySet()))
        assertNull(s.secretOf("Galaxy Tab"))
    }

    @Test fun `a hand pairing and an unpaired device stay as they are`() {
        val s = store()
        s.addPeer("Galaxy Tab", "h".repeat(64))
        assertEquals(emptySet<String>(), NearbyFromHub.apply(s, listOf(tab), emptySet(), emptySet()))
        assertEquals("h".repeat(64), s.secretOf("Galaxy Tab"))
        val t = store().also { it.removePeer("Galaxy Tab") }
        assertEquals(emptySet<String>(), NearbyFromHub.apply(t, listOf(tab), emptySet(), setOf("Galaxy Tab")))
        assertNull(t.secretOf("Galaxy Tab"))
    }
}
