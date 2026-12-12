package chimahon.srs

import android.content.Context
import chimahon.mine.MineCard
import chimahon.mine.MineResult
import chimahon.mine.MineTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kumahub.srs.Srs

class OwnCardsTarget(private val context: Context, private val meaning: () -> String = { "" }) : MineTarget {
    override suspend fun add(card: MineCard, count: () -> Unit): MineResult =
        withContext(Dispatchers.IO) {
            KumapieCards.of(context)?.let { return@withContext it.mine(card, meaning(), count) }
            val (isNew, mined) = synchronized(Cards.store(context).mineLock) {
                (Cards.find(context, card.word, card.reading) == null) to Cards.addMined(
                    context, card.word, card.reading, card.sentence, meaning(), card.show, card.episode,
                    page = null, image = card.image,
                )
            }
            if (isNew) count()
            MineResult.Added(mined.id, isNew)
        }

    suspend fun delete(id: Long): Boolean? = withContext(Dispatchers.IO) {
        runCatching {
            KumapieCards.of(context)?.let { return@runCatching it.undoMine(id) }
            val store = Cards.store(context)
            val c = store.card(id)
            when {
                c == null -> false
                Srs.DELETED in c.tags.split(' ') -> null
                else -> {
                    store.updateCard(c.id, c.word, c.sentence, c.meaning, c.fields, c.tags + " " + Srs.DELETED)
                    SyncTrigger.request(context, "undo add")
                    true
                }
            }
        }.onFailure { android.util.Log.w("WordMine", "undo failed: $it") }.getOrDefault(false)
    }
}
