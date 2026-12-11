package chimahon.mine

import chimahon.anki.AnkiMediaWarning
import kotlinx.coroutines.CancellationException

class MineCard(
    val word: String,
    val reading: String,
    val sentence: String,
    val show: String?,
    val episode: String?,
    val image: ByteArray?,
)

sealed interface MineResult {
    data class Added(val id: Long, val fresh: Boolean = true, val own: Boolean = false, val undoId: Long? = null, val warnings: List<AnkiMediaWarning> = emptyList()) : MineResult
    data class Duplicate(val id: Long) : MineResult
    data class Open(val id: Long) : MineResult
    data class Failed(val message: String) : MineResult
    data object Denied : MineResult
    data object NotConfigured : MineResult
}

interface MineTarget {
    suspend fun add(card: MineCard, count: () -> Unit): MineResult
}

class Mine(
    private val stats: () -> Unit,
    private val syncHub: () -> Unit,
    private val syncKumapie: () -> Unit,
    private val log: (String) -> Unit,
) {
    suspend fun mine(
        card: MineCard,
        anki: MineTarget?,
        own: MineTarget,
        kumapie: Boolean,
        forceOpen: Boolean,
    ): MineResult {
        if (anki == null && forceOpen) return MineResult.NotConfigured
        val answer = if (anki != null) anki.add(card, stats) else MineResult.NotConfigured
        if (forceOpen || answer is MineResult.Open) return answer
        if (kumapie && anki != null) {
            if (answer is MineResult.Added || answer is MineResult.Duplicate) {
                try {
                    own.add(card) {}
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
            val got = own.add(card) {
                if (ankiLeftIt) runCatching { stats() }.onFailure { log("own card not counted in Stats: $it") }
            } as? MineResult.Added ?: return answer
            syncHub()
            if (answer is MineResult.NotConfigured || answer is MineResult.Denied) {
                MineResult.Added(got.id, got.fresh, own = true, undoId = got.id.takeIf { got.fresh })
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
