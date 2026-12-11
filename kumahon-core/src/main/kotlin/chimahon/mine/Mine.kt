package chimahon.mine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class MineCard(
    val word: String,
    val reading: String,
    val sentence: String,
    val show: String?,
    val episode: String?,
    val image: ByteArray?,
)

class Undo(private val target: MineTarget, val id: Long) {
    suspend fun run(): Boolean? = target.delete(id)
}

sealed interface MineResult {
    data class Added(val id: Long, val fresh: Boolean = true, val own: Boolean = false, val undo: Undo? = null) : MineResult
    data class Duplicate(val id: Long) : MineResult
    data class Open(val id: Long) : MineResult
    data class Failed(val message: String) : MineResult
    data object Denied : MineResult
    data object NotConfigured : MineResult
}

class WordLocks {
    private val mutexes = List(16) { Mutex() }

    suspend fun <T> withLock(key: String, block: suspend () -> T): T =
        mutexes[key.hashCode().ushr(1) % mutexes.size].withLock { block() }
}

interface MineTarget {
    suspend fun add(card: MineCard, locks: WordLocks, count: () -> Unit): MineResult
    suspend fun delete(id: Long): Boolean?
}

class Mine(
    private val stats: () -> Unit,
    private val syncHub: () -> Unit,
    private val syncKumapie: () -> Unit,
    private val log: (String) -> Unit,
    private val locks: WordLocks,
) {
    suspend fun mine(
        card: MineCard,
        anki: MineTarget,
        own: MineTarget,
        kumapie: Boolean,
        ankiEnabled: Boolean,
        forceOpen: Boolean,
    ): MineResult {
        if (!ankiEnabled && forceOpen) return MineResult.NotConfigured
        val answer = if (ankiEnabled) anki.add(card, locks, stats) else MineResult.NotConfigured
        if (forceOpen || answer is MineResult.Open) return answer
        if (kumapie && ankiEnabled) {
            if (answer is MineResult.Added || answer is MineResult.Duplicate) {
                try {
                    own.add(card, locks) {}
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("own card for ${card.word} failed: $e")
                }
                syncKumapie()
            }
            return answer
        }
        return try {
            val ankiLeftIt = answer is MineResult.NotConfigured || answer is MineResult.Denied || answer is MineResult.Failed
            val got = own.add(card, locks) {
                if (ankiLeftIt) runCatching { stats() }.onFailure { log("own card not counted in Stats: $it") }
            } as MineResult.Added
            syncHub()
            if (answer is MineResult.NotConfigured || answer is MineResult.Denied) {
                MineResult.Added(got.id, got.fresh, own = true, undo = if (got.fresh) Undo(own, got.id) else null)
            } else {
                answer
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("own card for ${card.word} failed: $e")
            answer
        }
    }
}
