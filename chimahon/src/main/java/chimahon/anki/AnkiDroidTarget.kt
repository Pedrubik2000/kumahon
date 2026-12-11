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
import chimahon.mine.MineCard
import chimahon.mine.MineResult
import chimahon.mine.MineTarget
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import chimahon.mine.WithLookupSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

private val addLocks = List(16) { Mutex() }
private const val TAG = "AnkiCardCreator"
private const val TRANSPARENT_IMAGE_DATA_URI =
    "data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw=="
private const val SCREENSHOT_MEDIA_PLACEHOLDER = "__chimahon_screenshot_media__"
private const val WORD_AUDIO_MEDIA_PLACEHOLDER = "__chimahon_word_audio_media__"
private const val SENTENCE_AUDIO_MEDIA_PLACEHOLDER = "__chimahon_sentence_audio_media__"
private val sentenceSession: WithLookupSession = { block ->
    Injekt.get<DictionaryRepository>().withSession { session ->
        session?.let { s -> block { text -> HoshiDicts.lookup(s, text, 20, 25).toList() } }
    }
}

class AnkiDroidTarget(
    private val context: Context,
    private val result: LookupResult,
    private val deck: String,
    private val model: String,
    private val fieldMapJson: String,
    private val tags: String,
    private val dupCheck: Boolean,
    private val dupScope: String,
    private val dupAction: String,
    private val sentence: String,
    private val offset: Int,
    private val media: MediaInfo?,
    private val screenshotBytes: ByteArray?,
    private val sentenceAudioBytes: ByteArray?,
    private val sentenceAudioExtension: String,
    private val glossaryIndex: Int?,
    private val selection: String?,
    private val selectedDict: String?,
    private val popupSelection: String?,
    private val styles: List<DictionaryStyle>,
    private val forceOpen: Boolean,
    private val syncOnCreate: Boolean,
    private val mediaRequest: AnkiMediaRequest?,
) : MineTarget {
    var warnings: List<AnkiMediaWarning> = emptyList()
        private set

    override suspend fun add(card: MineCard, count: () -> Unit): MineResult {
        android.util.Log.d(TAG, "addToAnki: deck=$deck, model=$model, forceOpen=$forceOpen, glossaryIndex=$glossaryIndex")

        val bridge = AnkiDroidBridge(context)
        if (!bridge.hasPermission()) {
            return MineResult.Denied
        }

        val ownedPreparedFiles = mutableListOf<AnkiMediaSource.FileSource>()
        return try {
            val effectiveDeck = deck.ifBlank { bridge.ensureDefaultDeckName() }
            val effectiveModel = if (model.isBlank()) {
                bridge.ensureLapisModelName()
            } else {
                model
            }
            val effectiveFieldMapJson = if (
                LapisPreset.isBundledModelName(effectiveModel) && LapisPreset.isBlankFieldMap(fieldMapJson)
            ) {
                LapisPreset.defaultFieldMapJson
            } else {
                fieldMapJson
            }

            if (effectiveDeck.isBlank() || effectiveModel.isBlank()) {
                android.util.Log.w(TAG, "addToAnki: NotConfigured - deck or model is blank")
                return MineResult.NotConfigured
            }

            val fieldMap = CardFields.parseFieldMap(effectiveFieldMapJson)
            android.util.Log.d(TAG, "addToAnki: parsed fieldMap=$fieldMap")
            val cloze = if (sentence.isNotEmpty() && offset >= 0) {
                val boldTarget = selection?.takeIf { it.isNotEmpty() } ?: result.matched
                CardFields.buildCloze(sentence, offset, result.term.expression, result.term.reading, boldTarget)
            } else {
                null
            }

            val hasWordAudioMarker = fieldMap.values.any {
                it.contains("{${Marker.WORD_AUDIO}}") || it.contains("{${Marker.AUDIO}}")
            }
            val hasSentenceAudioMarker = fieldMap.values.any { it.contains("{${Marker.SENTENCE_AUDIO}}") }
            val hasScreenshotMarker = fieldMap.values.any { it.contains("{${Marker.SCREENSHOT}}") }

            val lockKey = "${if (dupScope == "deck") effectiveDeck else ""}\u0000${result.term.expression}"
            addLocks[lockKey.hashCode().ushr(1) % addLocks.size].withLock {
                var overwriteNoteId: Long? = null
                if (dupCheck || forceOpen) {
                    val targetDeckId = if (dupScope == "deck" && effectiveDeck.isNotBlank()) {
                        try {
                            bridge.getDeckId(effectiveDeck)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            null
                        }
                    } else {
                        null
                    }

                    val existing = bridge.findNotes(result.term.expression, null, targetDeckId)
                    if (existing.isNotEmpty()) {
                        if (forceOpen) return@withLock MineResult.Open(existing.first())
                        when (dupAction) {
                            "prevent" -> return@withLock MineResult.Duplicate(existing.first())
                            "open" -> return@withLock MineResult.Open(existing.first())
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
                        bridge,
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

                    val noteId = if (overwriteNoteId != null) {
                        bridge.updateNoteFields(overwriteNoteId, fields)
                        overwriteNoteId
                    } else {
                        bridge.addNote(
                            deckName = effectiveDeck,
                            modelName = effectiveModel,
                            fields = fields,
                            tags = tagList,
                        )
                    }
                    count()
                    if (syncOnCreate) bridge.triggerSync()
                    warnings = screenshotResult.warnings
                    MineResult.Added(noteId)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            MineResult.Denied
        } catch (e: Exception) {
            MineResult.Failed(e.message ?: "Unknown error")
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

    private suspend fun resolveDictionaryMediaPlaceholders(
        fields: Map<String, String>,
        exportMedia: ExportMediaContext,
        bridge: AnkiDroidBridge,
    ): Map<String, String> = withContext(Dispatchers.IO) {
        val references = exportMedia.references
        if (references.isEmpty()) return@withContext fields

        val media: List<Pair<DictionaryMediaReference, ByteArray?>> = Injekt.get<DictionaryRepository>().withSession { session ->
            references.map { ref ->
                ref to session?.let { runCatching { HoshiDicts.getMediaFile(it, ref.dictionary, ref.path) }.getOrNull() }
            }
        }
        val replacements = linkedMapOf<String, String>()
        for (reference in references) replacements[reference.placeholder] = TRANSPARENT_IMAGE_DATA_URI
        for ((reference, bytes) in media) {
            if (bytes != null) storeDictionaryMedia(reference, bytes, bridge)?.let { replacements[reference.placeholder] = it }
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
        val hash = java.security.MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }.take(12)
        return "chimahon_dict_$hash.$extension"
    }

    private fun generateScreenshotFilename(bytes: ByteArray): String {
        val hash = java.security.MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }.take(12)
        return "chimahon_$hash.webp"
    }

    private fun generateSentenceAudioFilename(bytes: ByteArray, extension: String): String {
        val hash = java.security.MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }.take(12)
        val safeExtension = extension
            .substringBefore('?')
            .substringAfterLast('.', extension)
            .replace(Regex("[^A-Za-z0-9]"), "")
            .ifBlank { "m4a" }
            .lowercase()
        return "chimahon_sentence_$hash.$safeExtension"
    }
}