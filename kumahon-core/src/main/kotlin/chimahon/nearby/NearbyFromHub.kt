package chimahon.nearby

import kumahub.srs.NearbyPeers
import kumahub.srs.hub.HubStore

object NearbyFromHub {
    fun apply(store: HubStore, got: List<NearbyPeers.Peer>, via: Set<String>, hidden: Set<String>): Set<String> {
        val now = mutableSetOf<String>()
        got.forEach { p ->
            if (p.name in hidden || p.name == store.hubName) return@forEach
            if (p.name in store.peers() && p.name !in via) return@forEach
            if (store.secretOf(p.name) != p.secret) {
                store.removePeer(p.name)
                store.addPeer(p.name, p.secret)
            }
            now += p.name
        }
        (via - now).forEach { if (it !in hidden) store.removePeer(it) }
        return now
    }
}
