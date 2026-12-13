package chimahon.srs

import kumahub.srs.PeerPrefs
import kumahub.srs.PeerSync

object FollowHub {
    const val FOLLOWED = "followed_hub"

    class Main(val hub: String, val app: String?, val name: String? = null)

    class Sibling(val device: String, val hubName: String?)

    @Synchronized
    fun sync(peer: PeerSync, prefs: PeerPrefs, mainHub: () -> Main?, sibling: (String) -> Sibling?): Boolean =
        follow(peer, prefs, mainHub, sibling) && peer.sync()

    @Synchronized
    fun follow(peer: PeerSync, prefs: PeerPrefs, mainHub: () -> Main?, sibling: (String) -> Sibling?): Boolean {
        val main = mainHub()?.takeIf { it.hub.isNotBlank() }
            ?: return peer.paired() && prefs.get(FOLLOWED).let { it == null || it == peer.hub() }
        val hub = main.hub.trim()
        if (peer.paired() && peer.hub() == hub && prefs.get(FOLLOWED) == hub) return true
        val secret = PeerSync.newSecret()
        val s = sibling(secret) ?: return false
        for ((k, v) in listOf(
            PeerSync.HUB to hub, PeerSync.HUB_APP to main.app, PeerSync.SECRET to secret, PeerSync.PENDING_HUB to null,
            PeerSync.PENDING_SECRET to null, PeerSync.SINCE to null, PeerSync.DEVICE_NAME to s.device,
            PeerSync.NAME to (s.hubName ?: main.name ?: "kumapie"), PeerSync.PAIRED to "true", FOLLOWED to hub,
        )) prefs.put(k, v)
        return true
    }
}
