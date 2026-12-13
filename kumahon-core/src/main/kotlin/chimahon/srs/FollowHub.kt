package chimahon.srs

import kumahub.srs.PeerPrefs
import kumahub.srs.PeerSync

object FollowHub {
    const val FOLLOWED = "followed_hub"

    class Main(val hub: String, val app: String?)

    @Synchronized
    fun follow(peer: PeerSync, prefs: PeerPrefs, mainHub: () -> Main?, sibling: (String) -> String?): Boolean {
        val main = mainHub()?.takeIf { it.hub.isNotBlank() } ?: return peer.paired() && prefs.get(FOLLOWED) == peer.hub()
        val hub = main.hub.trim()
        if (peer.paired() && peer.hub() == hub && prefs.get(FOLLOWED) == hub) return true
        val secret = PeerSync.newSecret()
        val name = sibling(secret) ?: return false
        peer.adoptSibling(hub, name, secret, main.app)
        prefs.put(FOLLOWED, hub)
        return true
    }
}
