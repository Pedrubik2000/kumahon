package chimahon.anki

import android.content.Context
import chimahon.DictionaryRepository
import chimahon.DictionaryStyle
import chimahon.HoshiDicts
import chimahon.LookupResult
import chimahon.MediaInfo
import chimahon.audio.WordAudioService
import chimahon.mine.CardFields
import chimahon.mine.DictionaryMediaReference
import chimahon.mine.ExportMediaContext
import chimahon.mine.Marker
import chimahon.mine.WithLookupSession
import chimahon.srs.Cards
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// =============================================================================
// AnkiResult
// =============================================================================

sealed class AnkiResult {
    data class Success(val noteId: Long, val warnings: List<AnkiMediaWarning> = emptyList(), val own: Boolean = false, val ownCard: Long? = null) : AnkiResult() // own: only kumahon's store has the card (noteId is not an Anki note); ownCard: the id of the NEW own card this mine made, so Undo may delete it
    data class CardExists(val noteId: Long) : AnkiResult()
    data class OpenCard(val noteId: Long) : AnkiResult()
    data class Error(val message: String) : AnkiResult()
    data object PermissionDenied : AnkiResult()
    data object NotConfigured : AnkiResult()
}

object AnkiCardCreator {

    private const val TAG = "AnkiCardCreator"
    private const val TRANSPARENT_IMAGE_DATA_URI =
        "data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw=="
    private const val SCREENSHOT_MEDIA_PLACEHOLDER = "__chimahon_screenshot_media__"
    private const val WORD_AUDIO_MEDIA_PLACEHOLDER = "__chimahon_word_audio_media__"
    private const val SENTENCE_AUDIO_MEDIA_PLACEHOLDER = "__chimahon_sentence_audio_media__"
    private val addLocks = List(16) { Mutex() }
    private val sentenceSession: WithLookupSession = { block ->
        Injekt.get<DictionaryRepository>().withSession { session ->
            session?.let { s -> block { text -> HoshiDicts.lookup(s, text, 20, 25).toList() } }
        }
    }

    /** Decks [checkExistingCards] found missing in Anki (see there). */
    private val decksNotInAnki = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()


    /**
     * The Anki path as it always was ([addToAnkiOnly], kumapie first), then kumahon's own card store:
     * - kumapie present (it made the card, or had it): in the background, make this device's own card of the word (unless it
     *   has one) with this sentence as a context, then [Cards.sync] (kumapie's reviews of the word reach it as events).
     * - kumapie absent: make the card in the own store too (unless it has it) with its context; when Anki could not
     *   run (not configured, no permission) that makes the word mined: the answer is [AnkiResult.Success].
     * Opening a card (OpenCard) is not mining: nothing more.
     */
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
        // Anki switched off: opening a card is Anki's; AnkiDroid is never touched (no permission, no addNote).
        if (!ankiEnabled && forceOpen) return AnkiResult.NotConfigured
        val kumapie = chimahon.ocr.KumapieLink.present(context)
        val answer = if (!ankiEnabled && !kumapie) {
            AnkiResult.NotConfigured
        } else {
            addToAnkiOnly(
                context, result, deck, model, fieldMapJson, tags, dupCheck, dupScope, dupAction, sentence, offset, media,
                screenshotBytes, sentenceAudioBytes, sentenceAudioExtension, glossaryIndex, selection, selectedDict,
                popupSelection, styles, forceOpen, type, syncOnCreate, profileId, titleId, mediaRequest, ankiEnabled,
            )
        }
        if (forceOpen || answer is AnkiResult.OpenCard) return answer
        val word = result.term.expression
        val reading = result.term.reading
        // Anki off: falls through to the own store (mined cards never go to kumapie, Pedro 2026-11-26).
        if (kumapie && (ankiEnabled || answer is AnkiResult.Success || answer is AnkiResult.CardExists)) {
            // The own card is made here, under the store's lock (the UI is not waiting: the mine runs behind the Add button), so the
            // answer knows its id and Undo can delete it; only the sync with kumapie stays in the background.
            var made: Long? = null
            if (answer is AnkiResult.Success || answer is AnkiResult.CardExists) {
                try {
                    withContext(Dispatchers.IO) {
                        synchronized(Cards.store(context).mineLock) {
                            val had = Cards.find(context, word, reading) != null
                            val card = Cards.addMined(
                                context, word, reading, sentence, plainMeaning(result), media?.mangaTitle, media?.chapterName,
                                page = null, image = screenshotBytes,
                            )
                            if (!had) made = card.id
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("kumahon", "own card for $word failed: $e")
                }
                Cards.later { Cards.sync(context) }
            }
            // Anki off: there is no Anki note to add a screenshot to (the crop flow calls Anki unless own).
            val base = if (!ankiEnabled && answer is AnkiResult.Success) answer.copy(own = true) else answer
            return if (base is AnkiResult.Success && base.own && made != null) base.copy(ownCard = made) else base // an Anki note was made too: no Undo (it would leave the note)
        }
        return try {
            val (card, fresh) = withContext(Dispatchers.IO) {
                // kumahon: a NEW own card counts in Stats ("cards from reading") as an AnkiDroid note does in addToAnkiOnly;
                // a word that already has a card only gets a context. Stats reads this counter (LegacyStatsImporter).
                // One lock for "is it new" and the insert (addMined's own, re-entrant): two quick taps are one card, one count.
                val (isNew, mined) = synchronized(Cards.store(context).mineLock) {
                    (Cards.find(context, word, reading) == null) to Cards.addMined(
                        context, word, reading, sentence, plainMeaning(result), media?.mangaTitle, media?.chapterName,
                        page = null, image = screenshotBytes,
                    )
                }
                // not when the Anki step made (and counted) a note, or found one: without kumapie this branch runs for those too
                val ankiLeftIt = answer is AnkiResult.NotConfigured || answer is AnkiResult.PermissionDenied || answer is AnkiResult.Error
                (mined to isNew).also {
                    if (isNew && ankiLeftIt) {
                        runCatching { com.canopus.chimareader.data.AnkiStatsStorage.addCard(context, type, profileId = profileId, titleId = titleId) }
                            .onFailure { android.util.Log.w("kumahon", "own card not counted in Stats: $it") }
                    }
                }
            }
            chimahon.srs.SyncTrigger.request(context, "mined")
            if (answer is AnkiResult.NotConfigured || answer is AnkiResult.PermissionDenied) AnkiResult.Success(card.id, own = true, ownCard = card.id.takeIf { fresh }) else answer // an Anki note was made: no Undo (it would leave the note)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("kumahon", "own card for $word failed: $e")
            answer
        }
    }

    /** The glossary as plain text (dictionary names left out), one entry per line. */
    fun plainMeaning(result: LookupResult): String =
        CardFields.buildGlossaryPlain(result.term.glossaries, noDictTag = true).split("<br>")
            .joinToString("\n") { android.text.Html.fromHtml(it, android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim() }
            .trim()

    private suspend fun addToAnkiOnly(
        context: Context,
        result: LookupResult,
        deck: String,
        model: String,
        fieldMapJson: String,
        tags: String,
        dupCheck: Boolean,
        dupScope: String,
        dupAction: String,
        sentence: String,
        offset: Int,
        media: MediaInfo?,
        screenshotBytes: ByteArray?,
        sentenceAudioBytes: ByteArray?,
        sentenceAudioExtension: String,
        glossaryIndex: Int?,
        selection: String?,
        selectedDict: String?,
        popupSelection: String?,
        styles: List<DictionaryStyle>,
        forceOpen: Boolean,
        type: String?,
        syncOnCreate: Boolean,
        profileId: String,
        titleId: String?,
        mediaRequest: AnkiMediaRequest?,
        // false (Anki switched off): AnkiDroid is never touched (no permission, no lookup, no media, no addNote);
        // the card goes to the own store only.
        ankiEnabled: Boolean,
    ): AnkiResult {
        android.util.Log.d(TAG, "addToAnki: deck=$deck, model=$model, forceOpen=$forceOpen, glossaryIndex=$glossaryIndex")

        val bridge = AnkiDroidBridge(context)
        if (ankiEnabled && !bridge.hasPermission()) {
            return AnkiResult.PermissionDenied
        }

        val ownedPreparedFiles = mutableListOf<AnkiMediaSource.FileSource>()
        return try {
            val effectiveDeck = if (ankiEnabled) deck.ifBlank { bridge.ensureDefaultDeckName() } else deck
            val effectiveModel = if (model.isBlank() && ankiEnabled) {
                bridge.ensureLapisModelName()
            } else {
                model
            }
            val effectiveFieldMapJson = if (
                (LapisPreset.isBundledModelName(effectiveModel) || (!ankiEnabled && model.isBlank())) &&
                LapisPreset.isBlankFieldMap(fieldMapJson)
            ) {
                LapisPreset.defaultFieldMapJson
            } else {
                fieldMapJson
            }

            if (effectiveDeck.isBlank() || (ankiEnabled && effectiveModel.isBlank())) {
                android.util.Log.w(TAG, "addToAnki: NotConfigured - deck or model is blank")
                return AnkiResult.NotConfigured
            }

            val fieldMap = CardFields.parseFieldMap(effectiveFieldMapJson)
            android.util.Log.d(TAG, "addToAnki: parsed fieldMap=$fieldMap")
            val cloze = if (sentence.isNotEmpty() && offset >= 0) {
                // Use result.matched (the exact surface form the dictionary engine consumed)
                // so the bold window is precisely the word that was looked up, not the base form.
                // If the caller provided a manual selection override, use that instead.
                val boldTarget = selection?.takeIf { it.isNotEmpty() } ?: result.matched
                CardFields.buildCloze(sentence, offset, result.term.expression, result.term.reading, boldTarget)
            } else {
                null
            }

            // Anki off: no media (it is stored in AnkiDroid).
            val hasWordAudioMarker = ankiEnabled && fieldMap.values.any {
                it.contains("{${Marker.WORD_AUDIO}}") || it.contains("{${Marker.AUDIO}}")
            }
            val hasSentenceAudioMarker = ankiEnabled && fieldMap.values.any { it.contains("{${Marker.SENTENCE_AUDIO}}") }
            val hasScreenshotMarker = ankiEnabled && fieldMap.values.any { it.contains("{${Marker.SCREENSHOT}}") }

            // Keep duplicate lookup and insertion atomic for rapid repeated taps.
            val lockKey = "${if (dupScope == "deck") effectiveDeck else ""}\u0000${result.term.expression}"
            val addLock = addLocks[lockKey.hashCode().ushr(1) % addLocks.size]
            addLock.withLock {
                var overwriteNoteId: Long? = null
                if (ankiEnabled && (dupCheck || forceOpen)) {
                    val targetDeckId = if (dupScope == "deck" && effectiveDeck.isNotBlank()) {
                        try {
                            bridge.getDeckId(effectiveDeck)
                        } catch (e: Exception) {
                            null
                        }
                    } else {
                        null
                    }

                    val existing = bridge.findNotes(result.term.expression, null, targetDeckId)
                    if (existing.isNotEmpty()) {
                        if (forceOpen) return@withLock AnkiResult.OpenCard(existing.first())
                        when (dupAction) {
                            "prevent" -> return@withLock AnkiResult.CardExists(existing.first())
                            "open" -> return@withLock AnkiResult.OpenCard(existing.first())
                            "overwrite" -> overwriteNoteId = existing.first()
                        }
                    }
                }

                val eagerStill = screenshotBytes?.let { bytes ->
                    val filename = generateScreenshotFilename(bytes)
                    AnkiMediaSource.Bytes(
                        data = bytes,
                        preferredBaseName = filename.substringBeforeLast('.', filename),
                        extension = "webp",
                    )
                }
                val screenshotPreparation = when {
                    !hasScreenshotMarker -> null
                    mediaRequest?.screenshotProvider != null -> {
                        val prepared = try {
                            mediaRequest.screenshotProvider.prepare()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            android.util.Log.w(TAG, "addToAnki: failed to prepare screenshot media", e)
                            AnkiScreenshotPreparation.Failed(eagerStill)
                        }
                        prepared.withStillFallback(eagerStill)
                    }
                    eagerStill != null -> AnkiScreenshotPreparation.Still(eagerStill)
                    else -> null
                }
                if (screenshotPreparation is AnkiScreenshotPreparation.Animated) {
                    ownedPreparedFiles += screenshotPreparation.animation
                }

                val sentenceAudioSource = if (hasSentenceAudioMarker) {
                    val lazySource = try {
                        mediaRequest?.sentenceAudioProvider?.prepare()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        android.util.Log.w(TAG, "addToAnki: failed to prepare sentence audio", e)
                        null
                    }
                    // No recording (manga, novels): Android's own Japanese TTS reads the sentence.
                    lazySource ?: (sentenceAudioBytes?.let { it to sentenceAudioExtension }
                        ?: withContext(Dispatchers.IO) { SentenceTts.say(context, sentence) }?.let { it to "wav" })?.let { (bytes, extension) ->
                        val filename = generateSentenceAudioFilename(bytes, extension)
                        AnkiMediaSource.Bytes(
                            data = bytes,
                            preferredBaseName = filename.substringBeforeLast('.', filename),
                            extension = AnkiMediaNaming.safeExtension(filename, "m4a"),
                        )
                    }
                } else {
                    null
                }
                if (sentenceAudioSource is AnkiMediaSource.FileSource) {
                    ownedPreparedFiles += sentenceAudioSource
                }

                val wordAudioSource = if (hasWordAudioMarker) {
                    prepareWordAudio(result)
                } else {
                    null
                }

                val exportMedia = ExportMediaContext()
                val fieldsWithPlaceholders = withContext(Dispatchers.Default) {
                    CardFields.buildFields(
                        result,
                        fieldMap,
                        cloze,
                        media,
                        if (hasScreenshotMarker) SCREENSHOT_MEDIA_PLACEHOLDER else null,
                        if (hasWordAudioMarker) WORD_AUDIO_MEDIA_PLACEHOLDER else null,
                        if (hasSentenceAudioMarker) SENTENCE_AUDIO_MEDIA_PLACEHOLDER else null,
                        selectedDict,
                        popupSelection,
                        glossaryIndex,
                        styles,
                        exportMedia,
                        sentenceSession,
                    )
                }
                val tagsWithPlaceholders = withContext(Dispatchers.Default) {
                    // Split configured tags before rendering markers so commas from a
                    // resolved value (for example a title) stay inside one tag.
                    tags.split(",").map { template ->
                        CardFields.formatField(
                            template,
                            result,
                            cloze,
                            media,
                            if (hasScreenshotMarker) SCREENSHOT_MEDIA_PLACEHOLDER else null,
                            if (hasWordAudioMarker) WORD_AUDIO_MEDIA_PLACEHOLDER else null,
                            if (hasSentenceAudioMarker) SENTENCE_AUDIO_MEDIA_PLACEHOLDER else null,
                            selectedDict,
                            popupSelection,
                            glossaryIndex,
                            styles,
                            exportMedia,
                            sentenceSession,
                        )
                    }
                }

                // Check the caller's job from inside the non-cancellable
                // commit block. Cancellation observed before this check
                // prevents media and note writes; cancellation after it
                // cannot split those writes.
                val parentJob = currentCoroutineContext()[Job]
                withContext(NonCancellable) {
                    parentJob?.ensureActive()
                    mediaRequest?.onCommitStarted?.invoke()
                    val screenshotResult = AnkiScreenshotMediaCommitter(bridge::storeMedia)
                        .store(screenshotPreparation)
                    val wordAudioFilename = storeOptionalMedia(
                        bridge,
                        wordAudioSource,
                        "word audio",
                    )
                    val sentenceAudioFilename = storeOptionalMedia(
                        bridge,
                        sentenceAudioSource,
                        "sentence audio",
                    )
                    val fieldsWithDictionaryMedia = resolveDictionaryMediaPlaceholders(
                        fieldsWithPlaceholders,
                        exportMedia,
                        bridge.takeIf { ankiEnabled },
                    )
                    val fields = fieldsWithDictionaryMedia.mapValues { (_, value) ->
                        resolveMediaPlaceholders(
                            value,
                            screenshotResult.filename,
                            wordAudioFilename,
                            sentenceAudioFilename,
                        )
                    }
                    val tagList = tagsWithPlaceholders
                        .map { value ->
                            resolveMediaPlaceholders(
                                value,
                                screenshotResult.filename,
                                wordAudioFilename,
                                sentenceAudioFilename,
                            )
                        }
                        .mapNotNull(CardFields::normalizeAnkiTag)
                    android.util.Log.d(TAG, "addToAnki: built fields=$fields")

                    // Pedro 2026-11-26: mined cards are never sent to kumapie (only reviews reach it, through the hub sync).
                    val noteId = if (overwriteNoteId != null) {
                        bridge.updateNoteFields(overwriteNoteId, fields)
                        overwriteNoteId
                    } else if (!ankiEnabled) {
                        return@withContext AnkiResult.NotConfigured // AnkiDroid untouched: the caller uses kumahon's own store
                    } else {
                        bridge.addNote(
                            deckName = effectiveDeck,
                            modelName = effectiveModel,
                            fields = fields,
                            tags = tagList,
                        )
                    }
                    com.canopus.chimareader.data.AnkiStatsStorage.addCard(
                        context,
                        type,
                        profileId = profileId,
                        titleId = titleId,
                    )
                    if (syncOnCreate && ankiEnabled) bridge.triggerSync()
                    AnkiResult.Success(noteId, screenshotResult.warnings)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            AnkiResult.PermissionDenied
        } catch (e: Exception) {
            AnkiResult.Error(e.message ?: "Unknown error")
        } finally {
            ownedPreparedFiles.forEach { it.file.delete() }
        }
    }

    private fun AnkiScreenshotPreparation.withStillFallback(
        fallback: AnkiMediaSource.Bytes?,
    ): AnkiScreenshotPreparation =
        when (this) {
            is AnkiScreenshotPreparation.Animated -> {
                if (stillFallback == null && fallback != null) copy(stillFallback = fallback) else this
            }
            is AnkiScreenshotPreparation.Failed -> {
                if (stillFallback == null && fallback != null) copy(stillFallback = fallback) else this
            }
            else -> this
        }

    private suspend fun prepareWordAudio(result: LookupResult): AnkiMediaSource.Bytes? {
        return try {
            val wordAudioService = Injekt.get<WordAudioService>()
            val bestAudio = wordAudioService
                .findWordAudio(result.term.expression, result.term.reading)
                .firstOrNull()
                ?: return null
            val audioData = if (bestAudio.url.startsWith("chimahon-local://")) {
                val uri = android.net.Uri.parse(bestAudio.url)
                val sourceId = uri.host.orEmpty()
                val filePath = uri.path?.substring(1).orEmpty()
                wordAudioService.getAudioData(filePath, sourceId)
            } else {
                wordAudioService.fetchRemoteAudioData(bestAudio.url)
            } ?: return null
            val extension = android.net.Uri.parse(bestAudio.url).lastPathSegment
                ?.substringAfterLast('.', "mp3")
                ?.let { AnkiMediaNaming.safeExtension(it, "mp3") }
                ?: "mp3"
            val filename =
                "chimahon_audio_${result.term.expression}_${result.term.reading}_${System.currentTimeMillis()}.$extension"
            AnkiMediaSource.Bytes(
                data = audioData,
                preferredBaseName = filename.substringBeforeLast('.', filename),
                extension = extension,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w(TAG, "addToAnki: failed to prepare word audio", e)
            null
        }
    }

    private suspend fun storeOptionalMedia(
        bridge: AnkiDroidBridge,
        source: AnkiMediaSource?,
        description: String,
    ): String? {
        if (source == null) return null
        return try {
            bridge.storeMedia(source)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w(TAG, "addToAnki: failed to store $description media", e)
            null
        }
    }

    private fun resolveMediaPlaceholders(
        value: String,
        screenshotFilename: String?,
        wordAudioFilename: String?,
        sentenceAudioFilename: String?,
    ): String =
        value
            .resolveImagePlaceholder(SCREENSHOT_MEDIA_PLACEHOLDER, screenshotFilename)
            .resolveSoundPlaceholder(WORD_AUDIO_MEDIA_PLACEHOLDER, wordAudioFilename)
            .resolveSoundPlaceholder(SENTENCE_AUDIO_MEDIA_PLACEHOLDER, sentenceAudioFilename)

    private fun String.resolveImagePlaceholder(placeholder: String, filename: String?): String =
        if (filename == null) {
            replace("<img src=\"$placeholder\">", "").replace(placeholder, "")
        } else {
            replace(placeholder, filename)
        }

    private fun String.resolveSoundPlaceholder(placeholder: String, filename: String?): String =
        if (filename == null) {
            replace("[sound:$placeholder]", "").replace(placeholder, "")
        } else {
            replace(placeholder, filename)
        }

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
            // A deck Anki doesn't have (kumapie keeps the Mined decks' cards, since 2026-11-16) holds none of Anki's
            // cards: no lookup at all, instead of a failing deck query (and the bridge's error log) on every popup and
            // a fall back to the whole collection that flagged words carded in other decks.
            // ponytail: remembered per app run; a deck made in Anki later shows its "have it" marks after a restart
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

    private suspend fun resolveDictionaryMediaPlaceholders(
        fields: Map<String, String>,
        exportMedia: ExportMediaContext,
        bridge: AnkiDroidBridge?,
    ): Map<String, String> = withContext(Dispatchers.IO) {
        val references = exportMedia.references
        if (references.isEmpty()) return@withContext fields

        // only the bytes are read under the repository lock (close() cannot free the handle meanwhile); the AnkiDroid IPC runs outside it
        val media: List<Pair<DictionaryMediaReference, ByteArray?>> = if (bridge == null) emptyList() else Injekt.get<DictionaryRepository>().withSession { session ->
            references.map { ref ->
                ref to session?.let { runCatching { HoshiDicts.getMediaFile(it, ref.dictionary, ref.path) }.getOrNull() }
            }
        }
        val replacements = linkedMapOf<String, String>()
        for (reference in references) replacements[reference.placeholder] = TRANSPARENT_IMAGE_DATA_URI
        for ((reference, bytes) in media) {
            if (bytes != null) storeDictionaryMedia(reference, bytes, bridge!!)?.let { replacements[reference.placeholder] = it }
        }

        fields.mapValues { (_, value) ->
            replacements.entries.fold(value) { current, (placeholder, replacement) ->
                current.replace(placeholder, replacement)
            }
        }
    }

    private suspend fun storeDictionaryMedia(
        reference: DictionaryMediaReference,
        bytes: ByteArray,
        bridge: AnkiDroidBridge,
    ): String? = try {
        bridge.storeMedia(dictionaryMediaFilename(reference.path, bytes), bytes)
    } catch (e: Exception) {
        android.util.Log.w(TAG, "Failed to store dictionary media ${reference.path}", e)
        null
    }

    private fun dictionaryMediaFilename(path: String, bytes: ByteArray): String {
        val extension = path.substringBefore('?')
            .substringAfterLast('.', "png")
            .replace(Regex("[^A-Za-z0-9]"), "")
            .ifBlank { "png" }
            .lowercase()
        val hash = try {
            val digest = java.security.MessageDigest.getInstance("SHA-1").digest(bytes)
            digest.joinToString("") { "%02x".format(it) }.take(12)
        } catch (_: Exception) {
            System.currentTimeMillis().toString()
        }
        return "chimahon_dict_$hash.$extension"
    }

    private fun generateScreenshotFilename(bytes: ByteArray): String {
        val hash = try {
            val md = java.security.MessageDigest.getInstance("SHA-1")
            val digest = md.digest(bytes)
            digest.joinToString("") { "%02x".format(it) }.take(12)
        } catch (e: Exception) {
            "screenshot_${System.currentTimeMillis()}"
        }
        return "chimahon_$hash.webp"
    }

    private fun generateSentenceAudioFilename(bytes: ByteArray, extension: String): String {
        val hash = try {
            val md = java.security.MessageDigest.getInstance("SHA-1")
            val digest = md.digest(bytes)
            digest.joinToString("") { "%02x".format(it) }.take(12)
        } catch (e: Exception) {
            "audio_${System.currentTimeMillis()}"
        }
        val safeExtension = extension
            .substringBefore('?')
            .substringAfterLast('.', extension)
            .replace(Regex("[^A-Za-z0-9]"), "")
            .ifBlank { "m4a" }
            .lowercase()
        return "chimahon_sentence_$hash.$safeExtension"
    }
}
