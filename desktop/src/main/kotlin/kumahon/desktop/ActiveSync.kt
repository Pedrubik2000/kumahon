package kumahon.desktop

import chimahon.settings.ActiveProfile
import java.io.File

class ActiveSync(private val seenFile: File, private val store: DictionaryStore, private val call: () -> (String, String) -> String) {
    var onFollowed: () -> Unit = {}

    private fun seen() = runCatching { seenFile.readText().trim().toLong() }.getOrDefault(0L)

    @Synchronized fun pushed() = runCatching { seenFile.writeText(ActiveProfile.push(call(), store.activeId(), System.currentTimeMillis()).toString()) }
        .onFailure { System.err.println("active profile out: $it") }

    @Synchronized fun follow() = runCatching {
        val seen = seen()
        val current = store.activeId()
        ActiveProfile.follow(call(), current, seen) { id -> store.profiles().any { it.first == id } }?.let { (id, t) ->
            if (store.activeId() != current) return@let
            store.setActive(id)
            seenFile.writeText(maxOf(seen, t).toString())
            onFollowed()
        }
    }.onFailure { System.err.println("active profile in: $it") }
}
