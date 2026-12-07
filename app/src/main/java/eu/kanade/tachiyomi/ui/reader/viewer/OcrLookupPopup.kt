package eu.kanade.tachiyomi.ui.reader.viewer

import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.ui.dictionary.TabInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import chimahon.DictionaryRepository
import chimahon.KanjiEntry
import chimahon.KanjiResult
import chimahon.LookupResult
import chimahon.MediaInfo
import chimahon.anki.AnkiCardCreator
import chimahon.anki.AnkiMediaRequest
import chimahon.anki.AnkiMediaWarning
import chimahon.anki.AnkiResult
import chimahon.util.ImageEncoder
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.domain.ui.model.ThemeMode
import eu.kanade.presentation.theme.colorscheme.CustomColorScheme
import eu.kanade.tachiyomi.ui.dictionary.NativeDictionaryEntries
import eu.kanade.tachiyomi.ui.dictionary.NativeEntriesController
import eu.kanade.tachiyomi.ui.dictionary.DictionaryPreferences
import eu.kanade.tachiyomi.ui.dictionary.buildKanjiEntryJson
import eu.kanade.tachiyomi.ui.dictionary.getDictionaryColorScheme
import eu.kanade.tachiyomi.ui.dictionary.getDictionaryPaths
import eu.kanade.tachiyomi.ui.dictionary.orderLookupResultsForDisplay
import eu.kanade.tachiyomi.ui.glass.popup.GlassAnchorOutline
import eu.kanade.tachiyomi.ui.glass.popup.AltGroup
import eu.kanade.tachiyomi.ui.glass.popup.AltRow
import eu.kanade.tachiyomi.ui.glass.popup.GlassLookupCard
import eu.kanade.tachiyomi.ui.glass.popup.QuickAlts
import eu.kanade.tachiyomi.ui.glass.popup.QuickModel
import eu.kanade.tachiyomi.ui.glass.popup.WordCardLogic
import eu.kanade.tachiyomi.ui.glass.popup.WordMine
import eu.kanade.tachiyomi.ui.glass.popup.quickModel
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.UUID
import kotlin.math.roundToInt

/** Fire-and-forget scope for Anki mining jobs — survives popup dismissals */
private val miningScope = CoroutineScope(SupervisorJob() + Dispatchers.Main + kotlinx.coroutines.CoroutineExceptionHandler { _, e -> android.util.Log.w("OcrLookupPopup", "mining job failed: $e") })

private data class RecursivePopupRequest(
    val id: String = UUID.randomUUID().toString(),
    val query: String,
    val sentence: String,
    val sentenceOffset: Int,
    val tapX: Float? = null,
    val tapY: Float? = null,
    val anchorWidth: Float = 0f,
    val anchorHeight: Float = 0f,
    val deferredResult: kotlinx.coroutines.Deferred<chimahon.DictionaryRepository.LookupResult2>,
    val entryJsons: List<String>? = null,
)

@Composable
fun OcrLookupPopup(
    visible: Boolean = true,
    lookupString: String,
    fullText: String,
    charOffset: Int,
    onDismiss: () -> Unit,
    repository: DictionaryRepository,
    anchorX: Float,
    anchorY: Float,
    anchorWidth: Float = 0f,
    anchorHeight: Float = 0f,
    isVertical: Boolean,
    activeProfile: chimahon.anki.AnkiProfile,
    type: String = "manga",
    mediaInfo: MediaInfo? = null,
    screenshot: Bitmap? = null,
    onRequestScreenshot: (suspend () -> Bitmap?)? = null,
    onRequestSentenceAudio: (suspend () -> ByteArray?)? = null,
    mediaRequest: AnkiMediaRequest? = null,
    miningBusy: Boolean = false,
    launchMiningJob: ((suspend () -> Unit, (kotlinx.coroutines.Job) -> Unit) -> Boolean)? = null,
    onMiningBusy: () -> Unit = {},
    onAnkiMediaWarnings: (List<AnkiMediaWarning>) -> Unit = {},
    onCropTriggered: ((Long, Int?) -> Unit)? = null,
    initialLookupDeferred: kotlinx.coroutines.Deferred<chimahon.DictionaryRepository.LookupResult2>? = null,
    initialEntryJsons: List<String>? = null,
    usePopup: Boolean = true,
    onTermMatched: ((Int, Int) -> Unit)? = null,
    onContentReadyChange: ((Boolean) -> Unit)? = null,
    dismissOnOutsideTap: Boolean = false,
    isRecursiveChild: Boolean = false,
    modifier: Modifier = Modifier,
    titleId: String? = null,
    // Chimahon glass (pref glassUi): always beside the word, on the side with more room; glass frame.
    glass: Boolean = false,
    /** Word card A (E10): a lookup whose match is a lone particle (は が を ...) opens no card. The reader's OCR tap only. */
    skipParticles: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isLoading by remember {
        mutableStateOf(initialLookupDeferred?.isCompleted != true)
    }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var lookupStackState by remember { mutableStateOf(LookupStack()) }
    val currentFrame = lookupStackState.currentFrame
    val results = currentFrame?.results ?: emptyList()
    val styles = currentFrame?.styles ?: emptyList()
    val mediaDataUris = currentFrame?.mediaDataUris ?: emptyMap()
    val existingExpressions = currentFrame?.existingExpressions ?: emptySet()
    val entryJsons = currentFrame?.entryJsons
    chimahon.ocr.KumapieColours.sentence = currentFrame?.sentence ?: fullText
    // where a rating in this popup's rating row happened (a context of the card); none once the popup is closed
    androidx.compose.runtime.DisposableEffect(visible, mediaInfo) {
        chimahon.ocr.KumapieColours.place = mediaInfo?.takeIf { visible }?.let { it.mangaTitle to it.chapterName }
        onDispose { chimahon.ocr.KumapieColours.place = null }
    }
    var childPopupRequest by remember { mutableStateOf<RecursivePopupRequest?>(null) }
    val entries = remember(context) { NativeEntriesController(context) }
    var contentReady by remember(visible) { mutableStateOf(false) }
    // Tracks the lookupGeneration value at the time content was last painted.
    // Used to distinguish a fresh lookup (hide stale content) from a same-lookup
    // invalidation like an Anki-status patch (keep content visible).
    var lastRenderedLookupGeneration by remember { mutableIntStateOf(-1) }
    var lookupGeneration by remember { mutableIntStateOf(0) }

    fun dismissPopup() {
        if (!isRecursiveChild) {
            childPopupRequest = null
        }
        onDismiss()
    }

    androidx.compose.runtime.DisposableEffect(visible) {
        val previous = NativeEntriesController.top
        if (visible) NativeEntriesController.top = entries
        onDispose { if (NativeEntriesController.top === entries) NativeEntriesController.top = previous }
    }
    // scrolling the entries closes a nested popup
    LaunchedEffect(childPopupRequest != null) {
        if (childPopupRequest != null) androidx.compose.runtime.snapshotFlow { entries.list.isScrollInProgress }.collect { if (it) childPopupRequest = null }
    }

    val density = LocalDensity.current
    // Popup option D (Thumb bar): the Glass card; nested lookups (recursive children) keep the plain glass frame.
    val glassCard = glass && !isRecursiveChild
    // outside a Glass screen (the screen overlay, the player) nothing else keeps the light / dark mode current
    eu.kanade.presentation.glass.ResolveGlassDark() // the native entries are always drawn in the Glass look

    val dictionaryPreferences = remember { Injekt.get<DictionaryPreferences>() }
    val popupWidthPref by dictionaryPreferences.popupWidth().collectAsState()
    val popupHeightPref by dictionaryPreferences.popupHeight().collectAsState()
    val popupModePref by dictionaryPreferences.popupMode().collectAsState()
    val popupFontSizePref by dictionaryPreferences.fontSize().collectAsState()
    val eInkMode by dictionaryPreferences.eInkMode().collectAsState()
    val popupSwipeToDismissPref by dictionaryPreferences.popupSwipeToDismiss().collectAsState()
    val popupSwipeThresholdPref by dictionaryPreferences.popupSwipeThreshold().collectAsState()

    val ankiEnabled = activeProfile.ankiEnabled
    val ankiDeck = activeProfile.ankiDeck
    val ankiModel = activeProfile.ankiModel
    val ankiFieldMap = activeProfile.ankiFieldMap
    val ankiDupCheck = activeProfile.ankiDupCheck
    val ankiDupScope = activeProfile.ankiDupScope
    val ankiDupAction = activeProfile.ankiDupAction
    val ankiTags = activeProfile.ankiTags
    val cropMode = activeProfile.ankiCropMode
    val ankiSyncOnCreate = activeProfile.ankiSyncOnCreate

    val showFreqHarmonic by dictionaryPreferences.showFrequencyHarmonic().collectAsState()
    val showFreqAverage by dictionaryPreferences.showFrequencyAverage().collectAsState()
    val groupTerms by dictionaryPreferences.groupTerms().collectAsState()
    val showPitchDiagram by dictionaryPreferences.showPitchDiagram().collectAsState()
    val showPitchNumber by dictionaryPreferences.showPitchNumber().collectAsState()
    val showPitchText by dictionaryPreferences.showPitchText().collectAsState()
    val customCss by dictionaryPreferences.customCss().collectAsState()
    val wordAudioEnabled by dictionaryPreferences.wordAudioEnabled().collectAsState()
    val wordAudioAutoplay by dictionaryPreferences.wordAudioAutoplay().collectAsState()
    val groupPitches by dictionaryPreferences.groupPitches().collectAsState()
    val showNavigationButtons by dictionaryPreferences.showNavigationButtons().collectAsState()
    // Quick word card (settings: "Quick word card"): the native card first; null = today's popup (setting off, no result, no meaning text, an error building it)
    val quickCardPref by dictionaryPreferences.quickWordCard().collectAsState()
    var fullOpened by remember(lookupString, visible) { mutableStateOf(false) }
    // word card A: the result the quick card shows (0 = the match; a folded alternative picked = its index) and whether the folded rows are all open
    var quickPick by remember(results.firstOrNull()) { mutableIntStateOf(0) }
    var altsOpen by remember(results.firstOrNull()) { mutableStateOf(false) }
    var slowLookup by remember(lookupString, visible) { mutableStateOf(false) }
    LaunchedEffect(lookupString, visible) { if (visible && lookupString.isNotEmpty()) { delay(350); slowLookup = true } }
    val lookedUp = currentFrame?.query == lookupString
    val rootDone = lookupStackState.stack.firstOrNull()?.query == lookupString
    val status = when {
        !glass || !visible -> null
        errorMessage != null -> LookupStatus.Error
        slowLookup && (isLoading || !rootDone) -> LookupStatus.Loading
        rootDone && !isLoading && results.isEmpty() && currentFrame?.entryJsons == null -> LookupStatus.Empty
        else -> null
    }
    val quickCard = remember(results.firstOrNull(), quickPick, glassCard, quickCardPref, status) {
        if (glassCard && quickCardPref && lookedUp && status == null) quickModel(results.getOrNull(quickPick), context) else null
    }
    val altGlosses = remember(results) { results.map { r -> lazy { quickModel(r, context)?.meaning?.lines?.firstOrNull().orEmpty() } } } // each row's model once
    val quickAlts = remember(results, quickPick, altsOpen, quickCard != null) {
        if (quickCard == null || results.size < 2) null else {
            val (shown, more) = WordCardLogic.fold(WordCardLogic.groups(results.map { WordCardLogic.Cand(it.term.expression, it.term.reading, it.matched) }, quickPick), altsOpen)
            QuickAlts(
                shown.map { g -> AltGroup(g.kind.title, g.indices.map { i -> AltRow(i, results[i].term.expression, altGlosses[i].value) }) },
                more, results.getOrNull(quickPick)?.term?.expression.takeIf { quickPick != 0 }, { quickPick = it }, { altsOpen = true },
            )
        }
    }
    if (skipParticles && !isRecursiveChild) LaunchedEffect(results.firstOrNull()) {
        if (currentFrame?.query == lookupString && results.firstOrNull()?.let { !WordCardLogic.opensCard(it.matched) } == true) dismissPopup()
    }
    var quickWrapPx by remember(results.firstOrNull(), lookupString, status) { mutableIntStateOf(0) }
    var chromePx by remember { mutableIntStateOf(0) }
    val showQuick = quickCard != null && !fullOpened && lookedUp // never the last word's card for a frame
    // until the card has said how tall it is, the popup stays invisible: it appears once at its final size and place
    // (Pedro, 2026-12-04: drawn at full height for two frames, then shrinking and moving, felt weird)
    val quickMeasuring = (showQuick || status != null) && quickWrapPx == 0
    // the popup is quick-sized from the tap until the results say there is nothing to draw
    val quickLayout = glassCard && !fullOpened && (status != null || quickCardPref && (currentFrame?.query != lookupString || quickCard != null))

    val systemIsDark = isSystemInDarkTheme()
    val themeMode by dictionaryPreferences.themeMode().collectAsState()
    val customColor by dictionaryPreferences.customColor().collectAsState()

    val uiPreferences = remember { Injekt.get<UiPreferences>() }
    val seedColor = if (customColor == 0) uiPreferences.colorTheme().get() else customColor
    val isAmoled = themeMode == "pure_black"
    val isDark = remember(seedColor, customColor, systemIsDark, themeMode) {
        when (themeMode) {
            "dark", "pure_black" -> true
            "light" -> false
            else -> if (customColor != 0) Color(seedColor).luminance() < 0.5f else systemIsDark
        }
    }
    val colorScheme = remember(isDark, isAmoled, seedColor) {
        getDictionaryColorScheme(isDark, isAmoled, seedColor)
    }
    val bgColor = remember(isDark, isAmoled, seedColor, colorScheme) {
        if (isAmoled && isDark) Color.Black else colorScheme.surface
    }

    /** Perform a dictionary lookup and push a new frame onto the stack. */
    fun pushLookup(
        query: String,
        isRecursive: Boolean = false,
        sentenceContext: String = fullText,
        sentenceOffsetContext: Int = charOffset,
        deferredResult: kotlinx.coroutines.Deferred<chimahon.DictionaryRepository.LookupResult2>? = null,
        entryJsons: List<String>? = null,
    ) {
        if (entryJsons != null) {
            val frame = LookupFrame(
                id = UUID.randomUUID().toString(),
                query = query,
                sentence = sentenceContext,
                sentenceOffset = sentenceOffsetContext,
                results = emptyList(),
                styles = emptyList(),
                mediaDataUris = emptyMap(),
                existingExpressions = emptySet(),
                entryJsons = entryJsons,
            )
            lookupStackState = lookupStackState.push(frame)
            errorMessage = null
            isLoading = false
            return
        }

        val cleanQuery = if (isRecursive) {
            LookupStack.cleanQuery(query)
        } else {
            query.trim()
        }

        if (isRecursive) {
            if (cleanQuery.isBlank()) return
            // Ignore if entirely ascii/english letters and numbers
            if (cleanQuery.all { it.code <= 127 }) return
        }

        val finalQuery = if (isRecursive) cleanQuery else query
        val generation = ++lookupGeneration
        if (!isRecursive) eu.kanade.tachiyomi.util.KumahonTiming.popupStep("lookup starts")
        contentReady = false
        val shouldShowLoading = !isRecursive && lastRenderedLookupGeneration < 0

        fun handleResult(result: chimahon.DictionaryRepository.LookupResult2, orderedResults: List<LookupResult>, phaseStart: Long) {
            if (generation != lookupGeneration) return
            if (isRecursive && result.results.isEmpty()) {
                if (shouldShowLoading) isLoading = false
                return
            }

            // Create frame and push immediately — popup shows NOW
            val frame = LookupFrame(
                id = UUID.randomUUID().toString(),
                query = finalQuery,
                sentence = sentenceContext,
                sentenceOffset = sentenceOffsetContext,
                results = orderedResults,
                styles = result.styles,
                mediaDataUris = result.mediaDataUris,
                existingExpressions = emptySet(),
            )

            lookupStackState = lookupStackState.push(frame)
            errorMessage = result.error

            isLoading = false

            if (!isRecursive && orderedResults.isNotEmpty()) {
                val firstMatched = orderedResults.firstOrNull()?.matched
                if (firstMatched != null) {
                    val charCount = firstMatched.codePointCount(0, firstMatched.length)
                    val matchOffset = finalQuery.indexOf(firstMatched).coerceAtLeast(0)
                    scope.launch(Dispatchers.Main) {
                        onTermMatched?.invoke(charCount, matchOffset)
                    }
                }
            }

            // Anki duplicate check runs in background, doesn't block UI
            if (ankiEnabled && orderedResults.isNotEmpty()) {
                val uniqueExpressions = orderedResults.map { it.term.expression }.distinct()
                scope.launch(Dispatchers.IO) {
                    val existing = AnkiCardCreator.checkExistingCards(
                        context = context,
                        expressions = uniqueExpressions,
                        deckName = ankiDeck,
                        dupScope = ankiDupScope,
                    )
                    withContext(Dispatchers.Main) {
                        lookupStackState = lookupStackState.patch(frame.id) { it.copy(existingExpressions = existing) }
                        Log.i(
                            "DictionaryPopup",
                            "anki_check_ms=${android.os.SystemClock.elapsedRealtime() - phaseStart} expressions=${uniqueExpressions.size}",
                        )
                    }
                }
            }

            // Load media in background
            scope.launch(Dispatchers.IO) {
                val media = repository.loadMediaAsync(finalQuery, orderedResults)
                if (media.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        lookupStackState = lookupStackState.patch(frame.id) { it.copy(mediaDataUris = media) }
                    }
                }
            }
        }

        val deferred = deferredResult ?: if (isRecursive) {
            // Recursive lookups: session is warm (~5-20ms), run synchronously
            // to avoid coroutine dispatch overhead. getDictionaryPaths has
            // internal caching so the stat call is fast.
            val termPaths = getDictionaryPaths(context, activeProfile)
            val result = runCatching {
                repository.lookup(finalQuery, termPaths, activeProfile.languageCode)
            }.getOrElse {
                chimahon.DictionaryRepository.LookupResult2(
                    results = emptyList(),
                    styles = emptyList(),
                    mediaDataUris = emptyMap(),
                    error = it.message,
                )
            }
            val orderedResults = orderLookupResultsForDisplay(result.results, activeProfile, context)
            handleResult(result, orderedResults, android.os.SystemClock.elapsedRealtime())
            return
        } else {
            scope.async(Dispatchers.IO) {
                val t0 = android.os.SystemClock.elapsedRealtime()
                val termPaths = getDictionaryPaths(context, activeProfile)
                repository.lookup(finalQuery, termPaths, activeProfile.languageCode)
                    .also { android.util.Log.i("KumahonTiming", "lookup timing ${android.os.SystemClock.elapsedRealtime() - t0} ms") }
            }
        }

        if (!deferred.isCompleted) {
            // Must await in a coroutine
            scope.launch {
                if (shouldShowLoading) {
                    isLoading = true
                }
                errorMessage = null
                val phaseStart = android.os.SystemClock.elapsedRealtime()
                try {
                    val result = deferred.await()
                    val orderedResults = withContext(Dispatchers.Default) {
                        orderLookupResultsForDisplay(result.results, activeProfile, context)
                    }
                    handleResult(result, orderedResults, phaseStart)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    if (generation != lookupGeneration) return@launch
                    errorMessage = e.message ?: "Lookup failed"
                    isLoading = false
                }
            }
        } else {
            // Synchronous lookup (no nested coroutine)
            // Session is warm, lookup is fast (~10-20ms) — no need for Dispatchers.IO hop
            errorMessage = null
            val phaseStart = android.os.SystemClock.elapsedRealtime()
            try {
                @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
                val result = deferred.getCompleted()
                val orderedResults = orderLookupResultsForDisplay(result.results, activeProfile, context)
                handleResult(result, orderedResults, phaseStart)
            } catch (e: Exception) {
                if (generation != lookupGeneration) return
                errorMessage = e.message ?: "Lookup failed"
                isLoading = false
            }
        }
    }
    val recursiveNavMode by dictionaryPreferences.recursiveLookupMode().collectAsState()

    val windowManager = context.getSystemService(android.view.WindowManager::class.java)!!
    val (screenWidthPx, screenHeightPx) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val bounds = windowManager.currentWindowMetrics.bounds
        Pair(bounds.width().toFloat(), bounds.height().toFloat())
    } else {
        @Suppress("DEPRECATION")
        val point = android.graphics.Point()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealSize(point)
        Pair(point.x.toFloat(), point.y.toFloat())
    }

    // the quick popup's limit; the card is as tall as its content up to it (less the chrome above the card)
    val quickCapDp = with(density) { minOf(480.dp, screenHeightPx.toDp() * (if (screenWidthPx.toDp() < 600.dp) 0.58f else 0.88f)) }
    val (maxWidthDp, maxHeightDp) = with(density) {
        val sw = screenWidthPx.toDp()
        val sh = screenHeightPx.toDp()
        if (glassCard) {
            if (quickLayout) return@with Pair(if (sw < 600.dp) sw - 20.dp else (if (quickCard?.char != null) 460.dp else 420.dp), minOf(quickCapDp, if (quickWrapPx > 0) (quickWrapPx + chromePx).toDp() else 480.dp))
            return@with Pair(
                if (sw < 600.dp) sw - 20.dp else minOf(520.dp, sw * 0.92f),
                if (sw < 600.dp) sh * 0.58f else minOf(680.dp, sh * 0.88f),
            )
        }
        val childMaxWidth = (sw - 12.dp).coerceAtLeast(120.dp)
        val childMaxHeight = maxOf(
            anchorY - with(density) { 12.dp.toPx() },
            screenHeightPx - anchorY - anchorHeight - with(density) { 12.dp.toPx() },
        ).toDp().coerceAtLeast(120.dp)
        Pair(
            if (isRecursiveChild) {
                popupWidthPref.dp.coerceAtMost(childMaxWidth).coerceAtLeast(120.dp)
            } else {
                popupWidthPref.dp.coerceIn(280.dp, sw * 0.9f)
            },
            if (isRecursiveChild) {
                popupHeightPref.dp.coerceAtMost(childMaxHeight).coerceAtLeast(120.dp)
            } else {
                popupHeightPref.dp.coerceIn(200.dp, sh * 0.8f)
            },
        )
    }

    val popupWidthPx = with(density) { maxWidthDp.toPx() }
    val popupHeightPx = with(density) { maxHeightDp.toPx() }

    val paddingPx = with(density) { 8.dp.toPx() }
    val gapPx = with(density) { (if (glassCard) 20.dp else 8.dp).toPx() }

    val screenshotFieldMapped = remember(ankiFieldMap) {
        try {
            val fieldMap = org.json.JSONObject(ankiFieldMap)
            fieldMap.keys().asSequence().any { key ->
                val value = fieldMap.getString(key)
                value.contains(chimahon.anki.Marker.SCREENSHOT)
            }
        } catch (e: Exception) {
            false
        }
    }

    val sentenceAudioFieldMapped = remember(ankiFieldMap) {
        try {
            val fieldMap = org.json.JSONObject(ankiFieldMap)
            fieldMap.keys().asSequence().any { key ->
                val value = fieldMap.getString(key)
                value.contains(chimahon.anki.Marker.SENTENCE_AUDIO)
            }
        } catch (e: Exception) {
            false
        }
    }

    /** The reader queues its mines (one at a time, in tap order); a player's own launcher keeps its busy check. True = taken; [onJob] gets the queued job. */
    fun submitMining(onJob: (kotlinx.coroutines.Job) -> Unit = {}, block: suspend () -> Unit): Boolean {
        val launcher = launchMiningJob
        if (launcher == null) {
            onJob(miningScope.launch { WordMine.queue.withLock { block() } })
            return true
        }
        if (miningBusy || !launcher(block, onJob)) {
            onMiningBusy()
            return false
        }
        return true
    }

    fun performAnkiLookup(
        index: Int,
        glossaryIndex: Int?,
        selectedDict: String? = null,
        popupSelection: String? = null,
        forceOpen: Boolean = false,
    ) {
        val result = results.getOrNull(index) ?: return
        val miningFrame = currentFrame
        val miningSentence = miningFrame?.sentence ?: fullText
        val miningOffset = result.matched
            .takeIf { it.isNotBlank() }
            ?.let { miningSentence.indexOf(it) }
            ?.takeIf { it >= 0 }
            ?: (miningFrame?.sentenceOffset ?: charOffset)

        // the mined frame's "already mined" set, from the stack as it is NOW (the frame captured here may be older)
        fun setExisting(expression: String, add: Boolean) {
            val id = miningFrame?.id ?: return
            lookupStackState = lookupStackState.patch(id) {
                it.copy(existingExpressions = if (add) it.existingExpressions + expression else it.existingExpressions - expression)
            }
        }
        fun updateStatus(expression: String) = setExisting(expression, true)
        fun revertStatus(expression: String) = setExisting(expression, false)

        val shouldUseCropMode = screenshotFieldMapped && cropMode == "crop" && onCropTriggered != null

        // Word card A: the press shows "Added" and the blue word at once (not in crop mode: that one ends in the crop screen); the card is
        // made behind, in tap order; a failure or an exception takes the blue back. Opening a card (forceOpen) is not a mine.
        val t0 = android.os.SystemClock.elapsedRealtime()
        val expr = result.term.expression
        val optimistic = !forceOpen && !shouldUseCropMode && expr !in (miningFrame?.existingExpressions ?: emptySet())
        val key = WordMine.key(expr, result.term.reading)
        val entry = if (forceOpen) null else WordMine.begin(key) { if (optimistic) revertStatus(expr) }
        if (optimistic) {
            updateStatus(expr)
            chimahon.ocr.KumapieColours.paintNow(expr, result.matched, "b")
            android.util.Log.i("KumahonTiming", "repaint timing ${android.os.SystemClock.elapsedRealtime() - t0} ms (optimistic blue)")
        }
        suspend fun guarded(body: suspend () -> AnkiResult?) {
            if (entry != null) entry.ran = true
            if (entry?.cancelled == true) { WordMine.drop(key, entry); return } // Undo came while it waited: nothing is written
            var answer: AnkiResult? = null
            try {
                answer = body()
            } finally {
                val ok = answer is AnkiResult.Success || answer is AnkiResult.CardExists || answer is AnkiResult.OpenCard
                if (entry != null) {
                    WordMine.finish(key, entry, ok, (answer as? AnkiResult.Success)?.ownCard)
                    if (!ok && optimistic && !entry.cancelled) withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) {
                        revertStatus(expr)
                        chimahon.ocr.KumapieColours.clear() // the real colours, from the store
                    }
                }
            }
        }
        val onJob: (kotlinx.coroutines.Job) -> Unit = { job -> if (entry != null) WordMine.attach(key, entry, job) }

        val taken = if (shouldUseCropMode) {
            submitMining(onJob) {
                guarded {
                    val sentenceAudioBytes = if (mediaRequest == null && sentenceAudioFieldMapped) {
                        onRequestSentenceAudio?.invoke()
                    } else {
                        null
                    }
                    if (entry != null && !entry.start()) return@guarded null
                    val ankiResult = AnkiCardCreator.addToAnki(
                        context = context,
                        result = result,
                        deck = ankiDeck,
                        model = ankiModel,
                        fieldMapJson = ankiFieldMap,
                        tags = ankiTags,
                        dupCheck = ankiDupCheck,
                        dupScope = ankiDupScope,
                        dupAction = ankiDupAction,
                        sentence = miningSentence,
                        offset = miningOffset,
                        media = mediaInfo,
                        sentenceAudioBytes = sentenceAudioBytes,
                        glossaryIndex = glossaryIndex,
                        selection = result.matched,
                        selectedDict = selectedDict,
                        popupSelection = popupSelection,
                        styles = styles,
                        forceOpen = forceOpen,
                        type = type,
                        syncOnCreate = ankiSyncOnCreate,
                        profileId = activeProfile.id,
                        titleId = titleId,
                        mediaRequest = mediaRequest,
                        ankiEnabled = ankiEnabled,
                    )
                    withContext(kotlinx.coroutines.Dispatchers.Main) {
                        when (ankiResult) {
                            is AnkiResult.Success -> {
                                onAnkiMediaWarnings(ankiResult.warnings)
                                updateStatus(expr)
                                // only the popup of the word that was mined closes (the reader may have moved on to another lookup)
                                if (miningFrame?.id == lookupStackState.currentFrame?.id) dismissPopup()
                                if (!ankiResult.own) onCropTriggered!!.invoke(ankiResult.noteId, glossaryIndex)
                            }
                            is AnkiResult.CardExists -> {
                                updateStatus(expr)
                                context.toast(MR.strings.anki_card_exists)
                            }
                            is AnkiResult.OpenCard -> {
                                updateStatus(expr)
                                chimahon.anki.AnkiDroidBridge(context).guiEditNote(ankiResult.noteId)
                            }
                            is AnkiResult.PermissionDenied -> if (!glassCard) context.toast(MR.strings.pref_anki_permission_denied)
                            is AnkiResult.Error -> if (!glassCard) context.toast(
                                context.stringResource(MR.strings.anki_card_error, ankiResult.message),
                            )
                            is AnkiResult.NotConfigured -> if (!glassCard) context.toast(MR.strings.anki_not_configured)
                        }
                        Unit
                    }
                    ankiResult
                }
            }
        } else {
            submitMining(onJob) {
                guarded {
                    val encoding = if (
                        mediaRequest == null &&
                        screenshotFieldMapped &&
                        cropMode != "no_screenshot"
                    ) {
                        onRequestScreenshot?.invoke()?.let { ImageEncoder.encode(it) }
                    } else {
                        null
                    }
                    val sentenceAudioBytes = if (mediaRequest == null && sentenceAudioFieldMapped) {
                        onRequestSentenceAudio?.invoke()
                    } else {
                        null
                    }
                    if (entry != null && !entry.start()) return@guarded null
                    val ankiResult = AnkiCardCreator.addToAnki(
                        context = context,
                        result = result,
                        deck = ankiDeck,
                        model = ankiModel,
                        fieldMapJson = ankiFieldMap,
                        tags = ankiTags,
                        dupCheck = ankiDupCheck,
                        dupScope = ankiDupScope,
                        dupAction = ankiDupAction,
                        sentence = miningSentence,
                        offset = miningOffset,
                        media = mediaInfo,
                        glossaryIndex = glossaryIndex,
                        screenshotBytes = encoding?.bytes,
                        sentenceAudioBytes = sentenceAudioBytes,
                        selection = result.matched,
                        selectedDict = selectedDict,
                        popupSelection = popupSelection,
                        styles = styles,
                        forceOpen = forceOpen,
                        type = type,
                        syncOnCreate = ankiSyncOnCreate,
                        profileId = activeProfile.id,
                        titleId = titleId,
                        mediaRequest = mediaRequest,
                        ankiEnabled = ankiEnabled,
                    )
                    android.util.Log.i("KumahonTiming", "mine timing ${android.os.SystemClock.elapsedRealtime() - t0} ms (${ankiResult::class.simpleName})")
                    withContext(kotlinx.coroutines.Dispatchers.Main) {
                        when (ankiResult) {
                            is AnkiResult.Success -> {
                                onAnkiMediaWarnings(ankiResult.warnings)
                                updateStatus(expr)
                                if (!ankiResult.own) context.toast(MR.strings.anki_card_added) // the own store: the card's button says it
                            }
                            is AnkiResult.CardExists -> {
                                updateStatus(expr)
                                context.toast(MR.strings.anki_card_exists)
                            }
                            is AnkiResult.OpenCard -> {
                                updateStatus(expr)
                                chimahon.anki.AnkiDroidBridge(context).guiEditNote(ankiResult.noteId)
                            }
                            // a card on screen says "Not added · Retry": toasts only where there is none
                            is AnkiResult.PermissionDenied -> if (!glassCard) context.toast(MR.strings.pref_anki_permission_denied)
                            is AnkiResult.Error -> if (!glassCard) context.toast(
                                context.stringResource(MR.strings.anki_card_error, ankiResult.message),
                            )
                            is AnkiResult.NotConfigured -> if (!glassCard) context.toast(MR.strings.anki_not_configured)
                        }
                        Unit
                    }
                    ankiResult
                }
            }
        }
        if (!taken) { // a player's mine is already running: nothing was queued, take the press back
            if (entry != null) WordMine.drop(key, entry)
            if (optimistic) { revertStatus(expr); chimahon.ocr.KumapieColours.clear() }
        }
    }

    val onAnkiLookup: ((Int, Int?, String?, String?, Boolean) -> Unit)? = { index, glossaryIndex, selectedDict, popupSelection, forceOpen ->
        performAnkiLookup(index, glossaryIndex, selectedDict, popupSelection, forceOpen)
    }

    // === Popup Positioning: priority-based 4-direction ===
    data class PopupLayoutResult(val x: Float, val y: Float, val widthPx: Float, val heightPx: Float)

    val layoutResult = remember(
        anchorX, anchorY, anchorWidth, anchorHeight,
        screenWidthPx, screenHeightPx, popupWidthPx, popupHeightPx, isVertical, popupModePref,
        isRecursiveChild, glass, glassCard,
    ) {
        val w: Float
        val h: Float
        val bestX: Float
        val bestY: Float

        val phoneCard = glassCard && screenWidthPx < with(density) { 600.dp.toPx() }
        when (if (phoneCard) "phone_card" else if (isRecursiveChild || glass) "floating" else popupModePref) {
            "phone_card" -> {
                // the card goes on the other half of the screen from the word (bottom when the word is up there, top when it is down), and
                // is cut to the room on that side, so it never covers the word
                w = minOf(popupWidthPx, screenWidthPx)
                val want = minOf(popupHeightPx, screenHeightPx)
                val below = screenHeightPx - (anchorY + maxOf(anchorHeight, 1f)) - gapPx - paddingPx
                val above = anchorY - gapPx - paddingPx
                val atBottom = if (below >= want) true else if (above >= want) false else below >= above
                // never under the card's fixed parts (header + bottom bar, ~220 dp): with less room than that on the bigger side it overlaps the word
                val floor = minOf(want, with(density) { 220.dp.toPx() })
                h = minOf(want, maxOf(if (atBottom) below else above, floor))
                bestX = (screenWidthPx - w) / 2f
                bestY = if (atBottom) screenHeightPx - h - paddingPx else paddingPx
            }
            "full_width" -> {
                w = screenWidthPx
                h = minOf(popupHeightPx, screenHeightPx)
                bestX = 0f
                val expH = anchorHeight
                val bottomY = screenHeightPx - h
                val overlapsWord = anchorWidth > 0f && anchorHeight > 0f &&
                    bottomY < anchorY + expH
                bestY = if (overlapsWord) 0f else bottomY
            }
            "full_height" -> {
                w = minOf(popupWidthPx, screenWidthPx * 0.5f, screenWidthPx - paddingPx * 2)
                h = screenHeightPx - paddingPx * 2
                val acx = anchorX + anchorWidth / 2f
                bestY = paddingPx
                bestX = if (acx < screenWidthPx / 2f) {
                    (screenWidthPx - w - paddingPx).coerceAtLeast(paddingPx)
                } else {
                    paddingPx
                }
            }
            else -> {
                w = minOf(popupWidthPx, screenWidthPx)
                h = minOf(popupHeightPx, screenHeightPx)

                val ax = anchorX
                val ay = anchorY
                val aw = anchorWidth
                val ah = anchorHeight
                val acx = ax + aw / 2f
                val acy = ay + ah / 2f

                val expW = maxOf(aw, 1f)
                val expH = maxOf(ah, 1f)

                // 4 candidate positions (top-left corner of popup)
                data class Pos(val x: Float, val y: Float)

                val right = Pos(ax + expW + gapPx, acy - h / 2f) // Right of full term
                val left = Pos(ax - w - gapPx, acy - h / 2f) // Left of anchor
                val below = Pos(acx - w / 2f, ay + expH + gapPx) // Below full term
                val above = Pos(acx - w / 2f, ay - h - gapPx) // Above anchor

                val all = listOf(right, left, below, above)

                // Priority order: 0=Right, 1=Left, 2=Below, 3=Above
                val order = if (isRecursiveChild) {
                    if (acy < screenHeightPx / 2f) listOf(2, 3, 0, 1) else listOf(3, 2, 0, 1)
                } else if (glass && isVertical) {
                    if (screenWidthPx - (ax + expW) >= ax) listOf(0, 1, 2, 3) else listOf(1, 0, 2, 3)
                } else if (glass) {
                    if (screenHeightPx - (ay + expH) >= ay) listOf(2, 3, 0, 1) else listOf(3, 2, 0, 1)
                } else if (isVertical) {
                    if (acx < screenWidthPx / 2f) listOf(0, 1, 2, 3) else listOf(1, 0, 2, 3)
                } else {
                    if (acy < screenHeightPx / 2f) listOf(2, 3, 0, 1) else listOf(3, 2, 0, 1)
                }

                var bx = paddingPx
                var by = paddingPx
                var found = false

                for (idx in order) {
                    val p = all[idx]
                    val maxCx = (screenWidthPx - w - paddingPx).coerceAtLeast(paddingPx)
                    val maxCy = (screenHeightPx - h - paddingPx).coerceAtLeast(paddingPx)
                    val cx = p.x.coerceIn(paddingPx, maxCx)
                    val cy = p.y.coerceIn(paddingPx, maxCy)

                    val overlaps = cx < ax + expW && cx + w > ax &&
                        cy < ay + expH && cy + h > ay

                    if (!overlaps) {
                        bx = cx
                        by = cy
                        found = true
                        break
                    }
                }

                if (!found) {
                    val pref = all[order[0]]
                    bestX = pref.x.coerceIn(paddingPx, (screenWidthPx - w - paddingPx).coerceAtLeast(paddingPx))
                    bestY = pref.y.coerceIn(paddingPx, (screenHeightPx - h - paddingPx).coerceAtLeast(paddingPx))
                } else {
                    bestX = bx
                    bestY = by
                }
            }
        }

        PopupLayoutResult(bestX, bestY, w, h)
    }

    val actualWidthDp = with(density) { layoutResult.widthPx.toDp() }
    val actualHeightDp = with(density) { layoutResult.heightPx.toDp() }

    LaunchedEffect(visible) {
        if (!visible) {
            entries.release()
            if (!isRecursiveChild) childPopupRequest = null
        }
    }

    LaunchedEffect(lookupString, ankiEnabled, ankiModel, visible) {
        if (!visible) return@LaunchedEffect
        if (lookupString.isBlank()) {
            lookupGeneration++
            lookupStackState = LookupStack()
            isLoading = false
            contentReady = false
            lastRenderedLookupGeneration = -1
            return@LaunchedEffect
        }
        // Reset the stack and load the initial term.
        // contentReady is intentionally NOT reset here — the warm shell keeps
        // the popup visible between lookups so the WebView never goes blank.
        // The renderer's onContentInvalidated callback will hide stale content
        // when a genuinely new lookup generation begins (see onContentReadyChange).
        lookupStackState = LookupStack()
        isLoading = false
        pushLookup(lookupString, deferredResult = initialLookupDeferred, entryJsons = initialEntryJsons)
    }

    fun recursiveSentence(sentence: String?) = LookupStack.sentence(sentence, currentFrame, fullText)

    fun recursiveOffset(sentence: String?, offset: Int?) =
        LookupStack.offset(sentence, offset, currentFrame, fullText, charOffset)

    // Callbacks forwarded from the WebView bridge
    val onRecursiveLookup: (String, String?, Int?, Float?, Float?, String?) -> Unit = { word, sentence, offset, x, y, type ->
        val targetSentence = recursiveSentence(sentence)
        val targetOffset = recursiveOffset(sentence, offset)
        if (type == "kanji") {
            val paths = getDictionaryPaths(context, activeProfile)
            val kanjiResult = runCatching {
                repository.queryKanji(word)
            }.getOrNull()
            val jsonStrings = kanjiResult?.entries?.map { e ->
                buildKanjiEntryJson(kanjiResult.character, e).toString()
            } ?: emptyList()
            if (recursiveNavMode == "popup") {
                val resolvedResult = CompletableDeferred(
                    chimahon.DictionaryRepository.LookupResult2(
                        results = emptyList(),
                        styles = emptyList(),
                        mediaDataUris = emptyMap(),
                        error = null,
                    ),
                )
                childPopupRequest = RecursivePopupRequest(
                    query = word,
                    sentence = targetSentence,
                    sentenceOffset = targetOffset,
                    deferredResult = resolvedResult,
                    entryJsons = jsonStrings,
                )
            } else {
                pushLookup(
                    query = word,
                    isRecursive = true,
                    sentenceContext = targetSentence,
                    sentenceOffsetContext = targetOffset,
                    entryJsons = jsonStrings,
                )
            }
        } else if (recursiveNavMode == "popup") {
            // Sync lookup (same warm path as pushLookup's recursive branch),
            // then create a child popup with the results — no parent WebView update.
            val cleanQuery = LookupStack.cleanQuery(word)
            if (cleanQuery.isNotBlank() && cleanQuery.any { it.code > 127 }) {
                val termPaths = getDictionaryPaths(context, activeProfile)
                val result = runCatching {
                    repository.lookup(cleanQuery, termPaths, activeProfile.languageCode)
                }.getOrElse {
                    chimahon.DictionaryRepository.LookupResult2(
                        results = emptyList(),
                        styles = emptyList(),
                        mediaDataUris = emptyMap(),
                        error = it.message,
                    )
                }
                val orderedResults = orderLookupResultsForDisplay(result.results, activeProfile, context)
                val matched = orderedResults.firstOrNull()?.matched
                if (!matched.isNullOrBlank()) {
                    val resolvedResult = CompletableDeferred(
                        chimahon.DictionaryRepository.LookupResult2(
                            results = orderedResults,
                            styles = result.styles,
                            mediaDataUris = result.mediaDataUris,
                            error = result.error,
                        ),
                    )
                    val matchedLength = matched.codePointCount(0, matched.length)
                    val cssScale = density.density
                    childPopupRequest = RecursivePopupRequest(
                        query = matched,
                        sentence = targetSentence,
                        sentenceOffset = targetOffset,
                        tapX = (x ?: 0f) * cssScale,
                        tapY = (y ?: 0f) * cssScale,
                        anchorWidth = matchedLength * 16f * cssScale,
                        anchorHeight = 20f * cssScale,
                        deferredResult = resolvedResult,
                    )
                }
            }
        } else {
            pushLookup(
                query = word,
                isRecursive = true,
                sentenceContext = targetSentence,
                sentenceOffsetContext = targetOffset,
            )
        }
    }
    val onTabSelect: (Int) -> Unit = { idx ->
        lookupStackState = lookupStackState.select(idx)
        errorMessage = null
    }
    val onBack: () -> Unit = {
        lookupStackState = lookupStackState.back()
        errorMessage = null
    }

    val outsideTapInteraction = remember { MutableInteractionSource() }
    val recursiveTabs = lookupStackState.buildTabs()
    val showRecursiveChrome = when (recursiveNavMode) {
        "stack" -> lookupStackState.activeIndex > 0
        "popup" -> false
        else -> recursiveTabs.size > 1
    }

    @Composable
    fun RecursiveLookupChrome() {
        if (!showRecursiveChrome) return
        if (glass) {
            if (recursiveNavMode == "stack") GlassBackRow(recursiveTabs.getOrNull(lookupStackState.activeIndex - 1)?.label.orEmpty(), onBack)
            else GlassTabRow(recursiveTabs, onTabSelect)
            return
        }
        val scrollState = rememberScrollState()
        val chromeBackground = if (eInkMode) {
            if (isDark) Color.Black else Color.White
        } else {
            bgColor
        }
        val chromeText = if (eInkMode) {
            if (isDark) Color.White else Color.Black
        } else {
            colorScheme.onSurface
        }
        val chromeBorder = if (eInkMode) chromeText else colorScheme.outlineVariant
        val chromeAccent = if (eInkMode) chromeText else colorScheme.primary
        val chromeOnAccent = if (eInkMode) chromeBackground else colorScheme.onPrimary
        val tabShape = RoundedCornerShape(if (eInkMode) 0.dp else 20.dp)

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    val stroke = 1.dp.toPx()
                    drawLine(
                        color = chromeBorder,
                        start = androidx.compose.ui.geometry.Offset(0f, size.height - stroke / 2f),
                        end = androidx.compose.ui.geometry.Offset(size.width, size.height - stroke / 2f),
                        strokeWidth = stroke,
                    )
                },
            color = chromeBackground,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scrollState)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                if (recursiveNavMode == "stack") {
                    Surface(
                        modifier = Modifier
                            .height(30.dp)
                            .clickable {
                                onBack()
                            },
                        shape = tabShape,
                        color = chromeBackground,
                        contentColor = chromeText,
                        border = BorderStroke(1.dp, chromeBorder),
                    ) {
                        Text(
                            text = "\u2190 Back",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        )
                    }
                } else {
                    recursiveTabs.forEachIndexed { index, tab ->
                        val active = tab.active
                        Surface(
                            modifier = Modifier
                                .height(30.dp)
                                .padding(end = 6.dp)
                                .clickable(enabled = !active) {
                                    onTabSelect(index)
                                },
                            shape = tabShape,
                            color = if (active) chromeAccent else Color.Transparent,
                            contentColor = if (active) chromeOnAccent else chromeText,
                            border = BorderStroke(
                                1.dp,
                                if (active) chromeAccent else chromeBorder,
                            ),
                            shadowElevation = if (active && !eInkMode) 2.dp else 0.dp,
                        ) {
                            Text(
                                text = tab.label.take(20) + if (tab.label.length > 20) "\u2026" else "",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun PopupCloseChrome() {
        val chromeBackground = if (eInkMode) {
            if (isDark) Color.Black else Color.White
        } else {
            bgColor
        }
        val chromeText = if (eInkMode) {
            if (isDark) Color.White else Color.Black
        } else {
            colorScheme.onSurface
        }
        val chromeBorder = if (eInkMode) chromeText else colorScheme.outlineVariant
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    val stroke = 1.dp.toPx()
                    drawLine(
                        color = chromeBorder,
                        start = Offset(0f, size.height - stroke / 2f),
                        end = Offset(size.width, size.height - stroke / 2f),
                        strokeWidth = stroke,
                    )
                },
            color = chromeBackground,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = lookupString.take(20) + if (lookupString.length > 20) "…" else "",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium,
                    color = chromeText,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    modifier = Modifier
                        .size(28.dp)
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                        ) { dismissPopup() },
                    shape = RoundedCornerShape(if (eInkMode) 0.dp else 14.dp),
                    color = Color.Transparent,
                    contentColor = chromeText,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "\u2715",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }

    @Composable
    fun PopupContent() {
        val swipeThreshold = with(density) { popupSwipeThresholdPref.dp.toPx() }
        Surface(
            modifier = modifier
                .width(actualWidthDp)
                .height(actualHeightDp)
                .alpha(if (!quickMeasuring && (showQuick || status != null || contentReady || isLoading || errorMessage != null)) 1f else 0f)
                .pointerInput(Unit) {
                    if (!popupSwipeToDismissPref) return@pointerInput
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val ignoreHeight = with(density) { 48.dp.toPx() }
                            if (down.position.y < ignoreHeight) continue

                            var totalDragX = 0f
                            var totalDragY = 0f
                            try {
                                drag(down.id) { change ->
                                    val delta = change.positionChange()
                                    totalDragX += delta.x
                                    totalDragY += delta.y
                                    // If horizontal swipe is dominant and exceeds threshold, dismiss
                                    if (kotlin.math.abs(totalDragX) > swipeThreshold &&
                                        kotlin.math.abs(totalDragX) > kotlin.math.abs(totalDragY) * 1.75f
                                    ) {
                                        dismissPopup()
                                        throw CancellationException("Dismissed by swipe")
                                    }
                                }
                            } catch (e: CancellationException) {
                                if (e.message != "Dismissed by swipe") throw e
                            }
                        }
                    }
                }
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) {
                    // Consume taps on the popup itself to prevent them from falling through to the reader
                },
            shape = if (glass) RectangleShape else RoundedCornerShape(if (eInkMode) 0.dp else 8.dp),
            color = if (glass) eu.kanade.presentation.glass.Glass.raised else eu.kanade.presentation.glass.Glass.panel,
            tonalElevation = 0.dp,
            shadowElevation = if (eInkMode) 0.dp else if (glass) 18.dp else 6.dp,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Column(Modifier.onSizeChanged { chromePx = it.height }) {
                RecursiveLookupChrome()
                if (recursiveNavMode == "popup" && dismissOnOutsideTap) {
                    PopupCloseChrome()
                }
                }
                val entriesBody: @Composable () -> Unit = {
                  Box(Modifier.fillMaxSize()) {
                    NativeDictionaryEntries(
                        results = results,
                        entryJsons = entryJsons,
                        media = mediaDataUris,
                        controller = entries,
                        profile = activeProfile,
                        existingExpressions = existingExpressions,
                        placeholder = if (isLoading || currentFrame == null) "" else "No results found",
                        cardOwnsFirst = glassCard,
                        wordAudioEnabled = wordAudioEnabled,
                        // Suppress autoplay when the popup is hidden (warm popup still in composition).
                        autoplay = visible && wordAudioAutoplay,
                        fontSize = popupFontSizePref,
                        showPitchDiagram = showPitchDiagram,
                        showPitchNumber = showPitchNumber,
                        showPitchText = showPitchText,
                        aiSense = !glass,
                        readyKey = lookupGeneration to isLoading,
                        onAnki = onAnkiLookup ?: { _, _, _, _, _ -> },
                        onLookup = { word, x, y, sentence, offset, type -> onRecursiveLookup(word, sentence, offset, x, y, type) },
                        onReady = {
                            if (!isLoading && currentFrame != null) {
                                if (!isRecursiveChild) eu.kanade.tachiyomi.util.KumahonTiming.popupStep("content ready, popup shown")
                                contentReady = true
                                lastRenderedLookupGeneration = lookupGeneration
                                onContentReadyChange?.invoke(true)
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )

                    if (errorMessage != null) {
                        Text(
                            text = errorMessage!!,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(16.dp).align(Alignment.Center),
                        )
                    }
                  }
                }
                if (status != null) {
                    key(status, lookupString) {
                        LookupStatusBody(
                            status = status,
                            query = currentFrame?.query ?: lookupString,
                            onRetry = { lookupStackState = LookupStack(); pushLookup(lookupString) },
                            onHeight = { quickWrapPx = it },
                        )
                    }
                } else if (glassCard) {
                    GlassLookupCard(
                        result = results.getOrNull(if (showQuick) quickPick else 0),
                        fallbackTitle = currentFrame?.query ?: lookupString,
                        existingExpressions = existingExpressions,
                        onPress = { which ->
                            val at = if (showQuick) quickPick else 0
                            val first = results.getOrNull(at)
                            val picked = if (at == 0) entries.selectedDict[0].orEmpty() else ""
                            when (which) {
                                "audio" -> first?.let { entries.audio(it.term.expression, it.term.reading) }
                                // duplicates prevented: a word already mined has no Mine (the page hid its button)
                                "mine" -> if (!(first != null && first.term.expression in existingExpressions && activeProfile.ankiDupAction == "prevent")) onAnkiLookup?.invoke(at, -1, picked, "", false)
                                "open" -> onAnkiLookup?.invoke(at, -1, picked, "", true)
                            }
                        },
                        onStep = { entries.step(it) },
                        onJump = { entries.jump(it) },
                        showPitchDiagram = showPitchDiagram,
                        showPitchNumber = showPitchNumber,
                        showPitchText = showPitchText,
                        audioEnabled = wordAudioEnabled,
                        arrowsEnabled = showNavigationButtons,
                        ankiEnabled = ankiEnabled,
                        phone = screenWidthPx < with(density) { 600.dp.toPx() },
                        quick = quickCard.takeIf { showQuick },
                        quickMedia = mediaDataUris,
                        onQuickHeight = { quickWrapPx = it },
                        quickMaxHeight = quickCapDp - with(density) { chromePx.toDp() },
                        onOpenFull = { fullOpened = true },
                        alts = quickAlts.takeIf { showQuick },
                        content = entriesBody,
                    )
                } else {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f)) { entriesBody() }
                }
            }
        }
    }

    // Warm shell: when not visible, render offscreen with alpha=0.
    // The WebView stays in composition, pageReady stays true.
    val hideOffset = (-10_000).dp

    if (usePopup) {
        if (visible) {
            Popup(
                offset = IntOffset(layoutResult.x.roundToInt(), layoutResult.y.roundToInt()),
                onDismissRequest = { dismissPopup() },
                properties = PopupProperties(
                    focusable = dismissOnOutsideTap,
                    dismissOnClickOutside = dismissOnOutsideTap,
                ),
            ) {
                // The popup is its own window: its touches never reach the activity.
                Box(
                    Modifier.pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Initial)
                                PageUpscaler.moved()
                            }
                        }
                    },
                ) { PopupContent() }
            }
        } else {
            // Offscreen — keeps composable alive
            Box(Modifier.offset(x = hideOffset, y = hideOffset).alpha(0f)) {
                PopupContent()
            }
        }
    } else {
        // drawn before the card so the card stays above it
        if (glassCard && visible && !quickMeasuring && (contentReady || showQuick || status != null) && anchorWidth > 0f && anchorHeight > 0f) {
            GlassAnchorOutline(anchorX, anchorY, anchorWidth, anchorHeight, layoutResult.x, layoutResult.y, layoutResult.widthPx, layoutResult.heightPx)
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (visible && !quickMeasuring && (showQuick || status != null || contentReady || isLoading || errorMessage != null)) 1f else 0f)
                .offset(
                    x = with(LocalDensity.current) { if (visible) layoutResult.x.toDp() else hideOffset },
                    y = with(LocalDensity.current) { if (visible) layoutResult.y.toDp() else hideOffset },
                ),
        ) {
            if (dismissOnOutsideTap) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                        ) {
                            dismissPopup()
                        },
                )
            }
            PopupContent()
        }
    }

    childPopupRequest?.let { request ->
        val closeChromePx = if (dismissOnOutsideTap && recursiveNavMode == "popup") {
            with(density) { 32.dp.toPx() }
        } else {
            0f
        }
        val tapScreenX = layoutResult.x + (request.tapX ?: layoutResult.widthPx / 2f)
        val tapScreenY = layoutResult.y + closeChromePx + (request.tapY ?: layoutResult.heightPx / 2f)
        OcrLookupPopup(
            visible = visible,
            lookupString = request.query,
            fullText = request.sentence,
            charOffset = request.sentenceOffset,
            onDismiss = { childPopupRequest = null },
            dismissOnOutsideTap = true,
            repository = repository,
            anchorX = tapScreenX,
            anchorY = tapScreenY,
            anchorWidth = request.anchorWidth,
            anchorHeight = request.anchorHeight,
            isVertical = isVertical,
            activeProfile = activeProfile,
            type = type,
            mediaInfo = mediaInfo,
            screenshot = screenshot,
            onRequestScreenshot = onRequestScreenshot,
            onRequestSentenceAudio = onRequestSentenceAudio,
            mediaRequest = mediaRequest,
            miningBusy = miningBusy,
            launchMiningJob = launchMiningJob,
            onMiningBusy = onMiningBusy,
            onAnkiMediaWarnings = onAnkiMediaWarnings,
            onCropTriggered = onCropTriggered,
            usePopup = usePopup,
            onTermMatched = null,
            onContentReadyChange = null,
            initialLookupDeferred = request.deferredResult,
            initialEntryJsons = request.entryJsons,
            isRecursiveChild = true,
            titleId = titleId,
            glass = glass,
        )
    }
}

private enum class LookupStatus { Loading, Empty, Error }

private fun Modifier.fadeEdges(left: Boolean, right: Boolean) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val f = 24.dp.toPx() / size.width
        if (left) drawRect(Brush.horizontalGradient(0f to Color.Transparent, f to Color.Black), blendMode = BlendMode.DstIn)
        if (right) drawRect(Brush.horizontalGradient((1f - f) to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
    }

@Composable
private fun GlassTabRow(tabs: List<TabInfo>, onSelect: (Int) -> Unit) {
    val state = rememberLazyListState()
    val selected = tabs.indexOfFirst { it.active }
    LaunchedEffect(selected) { if (selected >= 0) state.animateScrollToItem(selected) }
    LazyRow(
        state = state,
        modifier = Modifier.fillMaxWidth().fadeEdges(state.canScrollBackward, state.canScrollForward),
        contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
        itemsIndexed(tabs) { index, tab ->
            Text(
                text = tab.label,
                maxLines = 1,
                fontFamily = eu.kanade.presentation.glass.Glass.font,
                fontSize = 16.sp,
                fontWeight = if (tab.active) FontWeight.Bold else FontWeight.Normal,
                color = if (tab.active) eu.kanade.presentation.glass.Glass.ink else eu.kanade.presentation.glass.Glass.secondary,
                modifier = Modifier
                    .clickable(enabled = !tab.active, indication = null, interactionSource = remember { MutableInteractionSource() }) { onSelect(index) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp)
                    .wrapContentHeight(Alignment.CenterVertically),
            )
        }
    }
}

@Composable
private fun GlassBackRow(label: String, onBack: () -> Unit) {
    Row(
        Modifier
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onBack() }
            .heightIn(min = 48.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        eu.kanade.presentation.glass.GlassIcon("chevLeft", tint = eu.kanade.presentation.glass.Glass.secondary)
        Text(
            text = label,
            maxLines = 1,
            fontFamily = eu.kanade.presentation.glass.Glass.font,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = eu.kanade.presentation.glass.Glass.ink,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun LookupStatusBody(status: LookupStatus, query: String, onRetry: () -> Unit, onHeight: (Int) -> Unit) {
    val g = eu.kanade.presentation.glass.Glass
    @Composable
    fun quiet(text: String, size: Int = 16, top: Int = 0) = Text(text, color = g.secondary, fontFamily = g.font, fontSize = size.sp, lineHeight = (size * 1.5f).sp, modifier = Modifier.padding(top = top.dp))
    Column(Modifier.fillMaxWidth().onSizeChanged { onHeight(it.height) }.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 22.dp)) {
        when (status) {
            LookupStatus.Error -> {
                quiet("The dictionaries didn't load.")
                Row(
                    Modifier
                        .padding(top = 18.dp)
                        .background(g.soft2)
                        .clickable(onClick = onRetry)
                        .height(48.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    eu.kanade.presentation.glass.GlassIcon("refresh", tint = g.ink)
                    Text("Try again", color = g.ink, fontFamily = g.font, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
                }
            }
            else -> {
                Text(query, color = g.secondary, fontFamily = g.font, fontSize = eu.kanade.tachiyomi.ui.glass.popup.headSize(query.length, 32.sp), fontWeight = FontWeight.Bold, maxLines = 2)
                if (status == LookupStatus.Loading) {
                    quiet("Looking up $query…", top = 14)
                    listOf(0.4f to 22, 1f to 12, 0.7f to 12).forEach { (w, top) ->
                        Box(Modifier.padding(top = top.dp).fillMaxWidth(w).height(14.dp).background(g.soft2))
                    }
                } else {
                    Text(
                        buildAnnotatedString { append("No results for "); withStyle(SpanStyle(color = g.ink)) { append(query) } },
                        color = g.secondary, fontFamily = g.font, fontSize = 16.sp, lineHeight = 24.sp, modifier = Modifier.padding(top = 14.dp),
                    )
                    quiet("Select fewer characters, or tap one word.", size = 14, top = 4)
                }
            }
        }
    }
}
