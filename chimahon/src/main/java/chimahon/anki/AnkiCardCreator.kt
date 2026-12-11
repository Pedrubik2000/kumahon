package chimahon.anki

import android.content.Context
import chimahon.DictionaryStyle
import chimahon.LookupResult
import chimahon.MediaInfo
import chimahon.mine.CardFields
import chimahon.mine.Mine
import chimahon.mine.MineCard
import chimahon.mine.MineResult
import chimahon.mine.WordLocks
import chimahon.srs.Cards
import chimahon.srs.OwnCardsTarget
import kotlinx.coroutines.CancellationException

sealed class AnkiResult {
    data class Success(val noteId: Long, val warnings: List<AnkiMediaWarning> = emptyList(), val own: Boolean = false, val ownCard: Long? = null) : AnkiResult()
    data class CardExists(val noteId: Long) : AnkiResult()
    data class OpenCard(val noteId: Long) : AnkiResult()
    data class Error(val message: String) : AnkiResult()
    data object PermissionDenied : AnkiResult()
    data object NotConfigured : AnkiResult()
}

object AnkiCardCreator {

    private const val TAG = "AnkiCardCreator"
    private val locks = WordLocks()

    private val decksNotInAnki = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    suspend fun addToAnki(
        context: Context,
        result: LookupResult,
        deck: String,
        model: String,
        fieldMapJson: String,
        tags: String,
        dupCheck: Boolean,
        dupScope: String,
        dupAction: String,
        sentence: String = "",
        offset: Int = -1,
        media: MediaInfo? = null,
        screenshotBytes: ByteArray? = null,
        sentenceAudioBytes: ByteArray? = null,
        sentenceAudioExtension: String = "m4a",
        glossaryIndex: Int? = null,
        selection: String? = null,
        selectedDict: String? = null,
        popupSelection: String? = null,
        styles: List<DictionaryStyle> = emptyList(),
        forceOpen: Boolean = false,
        type: String? = null,
        syncOnCreate: Boolean = false,
        profileId: String = "",
        titleId: String? = null,
        mediaRequest: AnkiMediaRequest? = null,
        ankiEnabled: Boolean = true,
    ): AnkiResult {
        val anki = AnkiDroidTarget(
            context, result, deck, model, fieldMapJson, tags, dupCheck, dupScope, dupAction, sentence, offset, media,
            screenshotBytes, sentenceAudioBytes, sentenceAudioExtension, glossaryIndex, selection, selectedDict,
            popupSelection, styles, forceOpen, syncOnCreate, mediaRequest,
        )
        val mine = Mine(
            stats = { com.canopus.chimareader.data.AnkiStatsStorage.addCard(context, type, profileId = profileId, titleId = titleId) },
            syncHub = { chimahon.srs.SyncTrigger.request(context, "mined") },
            syncKumapie = { Cards.later { Cards.sync(context) } },
            log = { android.util.Log.w("kumahon", it) },
            locks = locks,
        )
        val card = MineCard(result.term.expression, result.term.reading, sentence, media?.mangaTitle, media?.chapterName, screenshotBytes)
        val answer = mine.mine(
            card, anki, OwnCardsTarget(context) { plainMeaning(result) },
            kumapie = chimahon.ocr.KumapieLink.present(context), ankiEnabled = ankiEnabled, forceOpen = forceOpen,
        )
        return when (answer) {
            is MineResult.Added -> AnkiResult.Success(answer.id, anki.warnings, answer.own, answer.undo?.id)
            is MineResult.Duplicate -> AnkiResult.CardExists(answer.id)
            is MineResult.Open -> AnkiResult.OpenCard(answer.id)
            is MineResult.Failed -> AnkiResult.Error(answer.message)
            MineResult.Denied -> AnkiResult.PermissionDenied
            MineResult.NotConfigured -> AnkiResult.NotConfigured
        }
    }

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
