package kumahon.desktop

import chimahon.settings.ActiveProfile
import java.io.File

class ActiveSync(private val seenFile: File, private val store: DictionaryStore, private val call: () -> (String, String) -> String) {
    private fun seen() = runCatching { seenFile.readText().trim().toLong() }.getOrDefault(0L)

    fun pushed() = runCatching { seenFile.writeText(ActiveProfile.push(call(), store.activeId(), System.currentTimeMillis()).toString()) }
        .onFailure { System.err.println("active profile out: $it") }

    fun follow() = runCatching {
        ActiveProfile.follow(call(), store.activeId(), seen()) { id -> store.profiles().any { it.first == id } }?.let { (id, t) ->
            store.setActive(id)
            seenFile.writeText(t.toString())
        }
    }.onFailure { System.err.println("active profile in: $it") }
}
