package chimahon.srs

import kumahub.srs.PeerPrefs
import kumahub.srs.PeerSync

object FollowHub {
    const val FOLLOWED = "followed_hub"

    @Synchronized
    fun follow(peer: PeerSync, prefs: PeerPrefs, mainHub: () -> String?, sibling: (String) -> String?): Boolean {
        val hub = mainHub()?.trim()?.ifEmpty { null } ?: return peer.paired() && prefs.get(FOLLOWED) == peer.hub()
        if (peer.paired() && peer.hub() == hub && prefs.get(FOLLOWED) == hub) return true
        val secret = PeerSync.newSecret()
        val name = sibling(secret) ?: return false
        peer.adoptSibling(hub, name, secret)
        prefs.put(FOLLOWED, hub)
        return true
    }
}
