package chimahon.srs

import kumahub.srs.PeerPrefs
import kumahub.srs.PeerSync

object FollowHub {
    const val FOLLOWED = "followed_hub"

    class Main(val hub: String, val app: String?, val name: String? = null)

    class Sibling(val device: String, val hubName: String?)

    @Synchronized
    fun follow(peer: PeerSync, prefs: PeerPrefs, mainHub: () -> Main?, sibling: (String) -> Sibling?): Boolean {
        val main = mainHub()?.takeIf { it.hub.isNotBlank() } ?: return peer.paired() && prefs.get(FOLLOWED) == peer.hub()
        val hub = main.hub.trim()
        if (peer.paired() && peer.hub() == hub && prefs.get(FOLLOWED) == hub) return true
        val secret = PeerSync.newSecret()
        val s = sibling(secret) ?: return false
        prefs.put(PeerSync.DEVICE_NAME, s.device)
        peer.adopt(hub, secret, s.hubName ?: main.name ?: "kumapie", main.app)
        prefs.put(FOLLOWED, hub)
        return true
    }
}
