package chimahon.anki

import android.content.Context
import chimahon.LookupResult
import chimahon.mine.CardFields
import chimahon.mine.Mine
import chimahon.srs.Cards
import kotlinx.coroutines.CancellationException

object AnkiCardCreator {

    private const val TAG = "AnkiCardCreator"

    private val decksNotInAnki = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun mineFor(context: Context, type: String?, profileId: String = "", titleId: String? = null, syncReason: String = "mined"): Mine = Mine(
        stats = { com.canopus.chimareader.data.AnkiStatsStorage.addCard(context, type, profileId = profileId, titleId = titleId) },
        syncHub = { chimahon.srs.SyncTrigger.request(context, syncReason) },
        syncKumapie = { Cards.later { Cards.sync(context) } },
        log = { android.util.Log.w("kumahon", it) },
    )

    fun plainMeaning(result: LookupResult): String =
        CardFields.buildGlossaryPlain(result.term.glossaries, noDictTag = true).split("<br>")
            .joinToString("\n") { android.text.Html.fromHtml(it, android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim() }
            .trim()

    suspend fun checkExistingCards(
        context: Context,
        expressions: List<String>,
        deckName: String = "",
        dupScope: String = "collection",
    ): Set<String> {
        val existing = mutableSetOf<String>()

        val bridge = AnkiDroidBridge(context)
        if (!bridge.hasPermission()) return existing

        val targetDeckId = if (dupScope == "deck" && deckName.isNotBlank()) {
            if (deckName in decksNotInAnki) return existing
            val id = try {
                bridge.getDeckId(deckName)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (id == null) {
                decksNotInAnki += deckName
                return existing
            }
            id
        } else {
            null
        }

        for (expr in expressions.distinct()) {
            try {
                val notes = bridge.findNotes(expr, null, targetDeckId)
                if (notes.isNotEmpty()) {
                    existing.add(expr)
                }
            } catch (e: Exception) {
                android.util.Log.w(TAG, "checkExistingCards failed for expr=$expr", e)
            }
        }
        return existing
    }
}
