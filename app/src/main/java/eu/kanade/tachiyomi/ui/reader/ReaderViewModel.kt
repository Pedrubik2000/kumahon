package eu.kanade.tachiyomi.ui.reader

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.ColorInt
import androidx.annotation.IntRange
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import chimahon.ocr.OcrBitmapDecoder
import chimahon.ocr.pageBlocks
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.chapter.model.toDbChapter
import eu.kanade.domain.manga.interactor.SetMangaViewerFlags
import eu.kanade.domain.manga.model.readerOrientation
import eu.kanade.domain.manga.model.readingMode
import eu.kanade.domain.source.interactor.GetIncognitoState
import eu.kanade.domain.track.interactor.TrackChapter
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.manga.components.ChapterDownloadAction
import eu.kanade.presentation.reader.stats.MangaStatsEstimate
import eu.kanade.tachiyomi.data.database.models.toDomainChapter
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.ocr.OcrFiles
import eu.kanade.tachiyomi.data.ocr.isOcrAllowedForLanguage
import eu.kanade.tachiyomi.data.ocr.pageRecognizer
import eu.kanade.tachiyomi.data.saver.Image
import eu.kanade.tachiyomi.data.saver.ImageSaver
import eu.kanade.tachiyomi.data.saver.Location
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.online.MetadataSource
import eu.kanade.tachiyomi.ui.dictionary.DictionaryPreferences
import eu.kanade.tachiyomi.ui.reader.chapter.ReaderChapterItem
import eu.kanade.tachiyomi.ui.reader.loader.ChapterLoader
import eu.kanade.tachiyomi.ui.reader.loader.DownloadPageLoader
import eu.kanade.tachiyomi.ui.reader.model.InsertPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.setting.ReaderOcrSource
import eu.kanade.tachiyomi.ui.reader.setting.ReaderOrientation
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import eu.kanade.tachiyomi.ui.reader.viewer.PageUpscaler
import eu.kanade.tachiyomi.ui.reader.viewer.Viewer
import eu.kanade.tachiyomi.ui.reader.viewer.fullText
import eu.kanade.tachiyomi.ui.reader.viewer.pager.PagerViewer
import eu.kanade.tachiyomi.ui.reader.viewer.pager.R2LPagerViewer
import eu.kanade.tachiyomi.util.chapter.filterDownloaded
import eu.kanade.tachiyomi.util.chapter.removeDuplicates
import eu.kanade.tachiyomi.util.chapter.withCurrent
import eu.kanade.tachiyomi.util.editCover
import eu.kanade.tachiyomi.util.lang.byteSize
import eu.kanade.tachiyomi.util.storage.DiskUtil
import eu.kanade.tachiyomi.util.storage.DiskUtil.MAX_FILE_NAME_BYTES
import eu.kanade.tachiyomi.util.storage.cacheImageDir
import exh.metadata.metadata.RaisedSearchMetadata
import exh.source.MERGED_SOURCE_ID
import exh.source.getMainSource
import exh.source.isEhBasedManga
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import tachiyomi.core.common.preference.toggle
import tachiyomi.core.common.storage.UniFileTempFileManager
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.launchNonCancellable
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat
import tachiyomi.decoder.ImageDecoder
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.interactor.GetMergedChaptersByMangaId
import tachiyomi.domain.chapter.interactor.UpdateChapter
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.service.getChapterSort
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.history.interactor.GetNextChapters
import tachiyomi.domain.history.interactor.UpsertHistory
import tachiyomi.domain.history.model.HistoryUpdate
import tachiyomi.domain.history.model.ReadingSession
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.GetFlatMetadataById
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.GetMergedMangaById
import tachiyomi.domain.manga.interactor.GetMergedReferencesById
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.source.local.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Instant
import java.util.Collections.emptyList
import java.util.Date
import kotlin.math.min

/**
 * Presenter used by the activity to perform background operations.
 */
class ReaderViewModel @JvmOverloads constructor(
    private val savedState: SavedStateHandle,
    private val sourceManager: SourceManager = Injekt.get(),
    private val downloadManager: DownloadManager = Injekt.get(),
    private val downloadProvider: DownloadProvider = Injekt.get(),
    private val tempFileManager: UniFileTempFileManager = Injekt.get(),
    private val imageSaver: ImageSaver = Injekt.get(),
    val readerPreferences: ReaderPreferences = Injekt.get(),
    private val basePreferences: BasePreferences = Injekt.get(),
    private val downloadPreferences: DownloadPreferences = Injekt.get(),
    private val trackPreferences: TrackPreferences = Injekt.get(),
    private val trackChapter: TrackChapter = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val getChaptersByMangaId: GetChaptersByMangaId = Injekt.get(),
    private val getNextChapters: GetNextChapters = Injekt.get(),
    private val upsertHistory: UpsertHistory = Injekt.get(),
    private val historyRepository: HistoryRepository = Injekt.get(),
    private val updateChapter: UpdateChapter = Injekt.get(),
    private val setMangaViewerFlags: SetMangaViewerFlags = Injekt.get(),
    private val getIncognitoState: GetIncognitoState = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    // SY -->
    private val uiPreferences: UiPreferences = Injekt.get(),
    private val getFlatMetadataById: GetFlatMetadataById = Injekt.get(),
    private val getMergedMangaById: GetMergedMangaById = Injekt.get(),
    private val getMergedReferencesById: GetMergedReferencesById = Injekt.get(),
    private val getMergedChaptersByMangaId: GetMergedChaptersByMangaId = Injekt.get(),
    // SY <--

    // Chimahon: OCR and dictionary
    private val ocrFiles: OcrFiles = Injekt.get(),
    private val dictionaryPreferences: DictionaryPreferences = Injekt.get(),
    private val ocrManager: eu.kanade.tachiyomi.data.ocr.OcrManager = uy.kohesive.injekt.Injekt.get(),
    private val localFileSystem: tachiyomi.source.local.io.LocalSourceFileSystem = Injekt.get(),
    private val application: Application = Injekt.get(),
    private val networkClient: okhttp3.OkHttpClient = Injekt.get<eu.kanade.tachiyomi.network.NetworkHelper>().client,
) : ViewModel() {

    private data class OcrCacheKey(
        val chapterId: Long,
        val pageIndex: Int,
        val ocrSource: ReaderOcrSource,
    )

    private val ocrCache = OcrPageCache<OcrCacheKey, List<eu.kanade.tachiyomi.ui.reader.viewer.OcrTextBlock>>(120)
    private val ocrDispatcher = Dispatchers.IO.limitedParallelism(2)
    private var ocrScanJob: Job? = null
    private val ocrDiagLoggedChapters = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
    private val hayaiText: eu.kanade.tachiyomi.data.ocr.HayaiText by lazy { Injekt.get() }
    private val hayaiDispatcher = Dispatchers.IO.limitedParallelism(1)
    private var hayaiJob: Job? = null
    @Volatile private var hayaiWanted: List<ReaderPage> = emptyList()
    private val hayaiTried = java.util.concurrent.ConcurrentHashMap.newKeySet<Pair<Long, Int>>()
    private val hayaiWhere = java.util.concurrent.ConcurrentHashMap<Pair<Long, Int>, eu.kanade.tachiyomi.data.ocr.HayaiText.PageState>()
    @Volatile private var hayaiShown: Pair<Long, Int>? = null
    @Volatile private var textShown: List<ReaderPage> = emptyList()
    private val mutableOcrUpdates = MutableSharedFlow<Pair<Long, Int>>(extraBufferCapacity = 16)
    val ocrUpdates = mutableOcrUpdates.asSharedFlow()

    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()

    private val eventChannel = Channel<Event>()
    val eventFlow = eventChannel.receiveAsFlow()

    /**
     * The manga loaded in the reader. It can be null when instantiated for a short time.
     */
    val manga: Manga?
        get() = state.value.manga

    val currentChapter: Chapter?
        get() = state.value.currentChapter?.chapter?.toDomainChapter()

    /**
     * The chapter id of the currently loaded chapter. Used to restore from process kill.
     */
    private var chapterId = savedState.get<Long>("chapter_id") ?: -1L
        set(value) {
            savedState["chapter_id"] = value
            field = value
        }

    /**
     * The visible page index of the currently loaded chapter. Used to restore from process kill.
     */
    private var chapterPageIndex = savedState.get<Int>("page_index") ?: -1
        set(value) {
            savedState["page_index"] = value
            field = value
        }

    private var lastMangaStatsTime: Long = SystemClock.elapsedRealtime()
    private var currentMangaStatsPage: ReaderPage? = null
    private val consumedMangaStatsPages = mutableSetOf<Int>()

    // state: the Glass title shows them live
    var mangaStatsSessionCharacters by androidx.compose.runtime.mutableIntStateOf(0)
        private set
    var mangaStatsSessionTimeMs by androidx.compose.runtime.mutableLongStateOf(0L)
        private set
    var mangaStatsTracking by mutableStateOf(true)
        private set
    var mangaStatsEstimate by mutableStateOf(MangaStatsEstimate())
        private set
    var showMangaStats by mutableStateOf(false)
        private set

    // KMK -->
    fun handleDownloadAction(chapter: Chapter, action: ChapterDownloadAction) {
        when (action) {
            ChapterDownloadAction.START -> downloadChapter(chapter)
            ChapterDownloadAction.START_NOW -> downloadManager.startDownloadNow(chapter.id)
            ChapterDownloadAction.CANCEL -> cancelDownload(chapter.id)
            ChapterDownloadAction.DELETE -> deleteChapter(chapter)
            ChapterDownloadAction.OCR -> runOcrForChapter(chapter)
            ChapterDownloadAction.DELETE_OCR -> deleteOcrForChapter(chapter)
        }
    }

    /**
     * @param chapter the chapter to download.
     */
    private fun downloadChapter(chapter: Chapter) {
        viewModelScope.launch {
            val manga = manga?.let {
                if (it.source == MERGED_SOURCE_ID) {
                    state.value.mergedManga?.get(chapter.mangaId) ?: return@launch
                } else {
                    it
                }
            } ?: return@launch
            downloadManager.downloadChapters(manga, listOf(chapter))
            downloadManager.startDownloads()
        }
    }

    private fun cancelDownload(chapterId: Long) {
        viewModelScope.launch {
            val activeDownload = downloadManager.getQueuedDownloadOrNull(chapterId) ?: return@launch
            downloadManager.cancelQueuedDownloads(listOf(activeDownload))
            // TODO: updateDownloadState(activeDownload.apply { status = Download.State.NOT_DOWNLOADED })
        }
    }

    private fun deleteChapter(chapter: Chapter) {
        viewModelScope.launchNonCancellable {
            try {
                val manga = if (manga?.source == MERGED_SOURCE_ID) {
                    state.value.mergedManga?.get(chapter.mangaId) ?: return@launchNonCancellable
                } else {
                    manga ?: return@launchNonCancellable
                }
                val source = sourceManager.get(manga.source) ?: return@launchNonCancellable
                downloadManager.deleteChapters(
                    listOf(chapter),
                    manga,
                    source,
                    ignoreCategoryExclusion = true,
                )
//                // KMK -->
//                if (source.isLocal()) {
//                    // TODO: Refresh chapters state for Local source
//                    fetchChaptersFromSource()
//                }
//                // KMK <--
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e)
            }
        }
    }
    // KMK <--

    /**
     * The chapter loader for the loaded manga. It'll be null until [manga] is set.
     */
    private var loader: ChapterLoader? = null

    /**
     * The time the chapter was started reading
     */
    private var chapterReadStartTime: Long? = null

    private var chapterToDownload: Download? = null

    private val unfilteredChapterList by lazy {
        val manga = manga!!
        runBlocking {
            // KMK -->
            if (manga.source == MERGED_SOURCE_ID) {
                getMergedChaptersByMangaId.await(manga.id, dedupe = false, applyFilter = false)
            } else {
                getChaptersByMangaId.await(manga.id, applyFilter = false)
            }
            // KMK <--
        }
    }

    /**
     * Chapter list for the active manga. It's retrieved lazily and should be accessed for the first
     * time in a background thread to avoid blocking the UI.
     */
    private val chapterList by lazy {
        val manga = manga!!
        // SY -->
        val (chapters, mangaMap) = runBlocking {
            if (manga.source == MERGED_SOURCE_ID) {
                getMergedChaptersByMangaId.await(manga.id, applyFilter = true) to
                    state.value.mergedManga
            } else {
                getChaptersByMangaId.await(manga.id, applyFilter = true) to null
            }
        }
        fun isChapterDownloaded(chapter: Chapter): Boolean {
            val chapterManga = mangaMap?.get(chapter.mangaId) ?: manga
            return downloadManager.isChapterDownloaded(
                chapterName = chapter.name,
                chapterScanlator = chapter.scanlator,
                chapterUrl = chapter.url,
                mangaTitle = chapterManga.ogTitle,
                sourceId = chapterManga.source,
            )
        }
        // SY <--

        val selectedChapter = chapters.find { it.id == chapterId }
            ?: error("Requested chapter of id $chapterId not found in chapter list")

        val chaptersForReader = when {
            (readerPreferences.skipRead().get() || readerPreferences.skipFiltered().get()) -> {
                val filteredChapters = chapters.filterNot {
                    when {
                        readerPreferences.skipRead().get() && it.read -> true
                        readerPreferences.skipFiltered().get() -> {
                            (manga.unreadFilterRaw == Manga.CHAPTER_SHOW_READ && !it.read) ||
                                (manga.unreadFilterRaw == Manga.CHAPTER_SHOW_UNREAD && it.read) ||
                                // SY -->
                                (
                                    manga.downloadedFilterRaw == Manga.CHAPTER_SHOW_DOWNLOADED &&
                                        !isChapterDownloaded(it)
                                    ) ||
                                (
                                    manga.downloadedFilterRaw == Manga.CHAPTER_SHOW_NOT_DOWNLOADED &&
                                        isChapterDownloaded(it)
                                    ) ||
                                // SY <--
                                (manga.bookmarkedFilterRaw == Manga.CHAPTER_SHOW_BOOKMARKED && !it.bookmark) ||
                                (manga.bookmarkedFilterRaw == Manga.CHAPTER_SHOW_NOT_BOOKMARKED && it.bookmark)
                        }
                        else -> false
                    }
                }

                if (filteredChapters.any { it.id == chapterId }) {
                    filteredChapters
                } else {
                    filteredChapters + listOf(selectedChapter)
                }
            }
            else -> chapters
        }

        chaptersForReader
            .sortedWith(getChapterSort(manga, sortDescending = false))
            .run {
                if (readerPreferences.skipDupe().get()) {
                    removeDuplicates(selectedChapter)
                } else {
                    this
                }
            }
            .run {
                if (basePreferences.downloadedOnly().get()) {
                    filterDownloaded(manga, mangaMap)
                } else {
                    this
                }
            }
            .map { it.toDbChapter() }
            .map(::ReaderChapter)
    }

    /** Chapters opened from the Glass volume list that [chapterList] (skip-read / skip-filtered) leaves out: one object each. */
    private val chapterCache = java.util.concurrent.ConcurrentHashMap<Long, ReaderChapter>()

    @Volatile
    private var fullChapters: List<Chapter>? = null

    /**
     * Every chapter of the manga in reading order, read from the database now: [chapterList] without the two skip steps
     * (skip read, skip filtered); excluded scanlators, duplicates and downloaded-only still apply.
     */
    private suspend fun loadAllChapters(): List<Chapter> {
        val manga = manga ?: return emptyList()
        val merged = manga.source == MERGED_SOURCE_ID
        val mangaMap = if (merged) state.value.mergedManga else null
        val chapters = if (merged) {
            getMergedChaptersByMangaId.await(manga.id, dedupe = true, applyFilter = true)
        } else {
            getChaptersByMangaId.await(manga.id, applyFilter = true)
        }
        // the chapter being read now (not the one the reader was opened on): the three steps below must never drop it
        val currentId = getCurrentChapter()?.chapter?.id ?: chapterId
        val current = chapters.find { it.id == currentId } ?: getCurrentChapter()?.chapter?.toDomainChapter()
        val selected = current ?: chapters.firstOrNull() ?: return emptyList()
        val sort = getChapterSort(manga, sortDescending = false)
        return chapters
            .sortedWith(sort)
            .run { if (readerPreferences.skipDupe().get()) removeDuplicates(selected) else this }
            .run { if (basePreferences.downloadedOnly().get()) filterDownloaded(manga, mangaMap) else this }
            // ponytail: a merged series counts as deduped even with its "dedupe" switch off; read the merge
            // reference if someone reads a no-dedupe merge from an excluded scanlator
            .withCurrent(current, sort, deduped = merged || readerPreferences.skipDupe().get())
            .also { fullChapters = it }
    }

    private suspend fun fullChapterList(): List<Chapter> = fullChapters ?: loadAllChapters()

    private fun resolveChapter(chapter: Chapter): ReaderChapter =
        resolveCached(chapter.id, chapterList, { it.chapter.id }, chapterCache) { ReaderChapter(chapter) }

    val incognitoMode: Boolean by lazy { getIncognitoState.await(manga?.source) }
    private val downloadAheadAmount = downloadPreferences.autoDownloadWhileReading().get()

    init {
        viewModelScope.launchIO { PageBookmarks.warm() }
        viewModelScope.launch { hayaiText.readAgain.collect { readTextAgain() } }

        // To save state
        state.map { it.viewerChapters?.currChapter }
            .distinctUntilChanged()
            .filterNotNull()
            // SY -->
            .drop(1) // allow the loader to set the first page and chapter id
            // SY <-
            .onEach { currentChapter ->
                if (chapterPageIndex >= 0) {
                    // Restore from SavedState
                    currentChapter.requestedPage = chapterPageIndex
                } else if (!currentChapter.chapter.read) {
                    currentChapter.requestedPage = currentChapter.chapter.last_page_read
                }
                chapterId = currentChapter.chapter.id!!
            }
            .launchIn(viewModelScope)

        // SY -->
        state.mapLatest { it.ehAutoscrollFreq }
            .distinctUntilChanged()
            .drop(1)
            .onEach { text ->
                val parsed = text.toDoubleOrNull()

                if (parsed == null || parsed <= 0 || parsed > 9999) {
                    readerPreferences.autoscrollInterval().set(-1f)
                    mutableState.update { it.copy(isAutoScrollEnabled = false) }
                } else {
                    readerPreferences.autoscrollInterval().set(parsed.toFloat())
                    mutableState.update { it.copy(isAutoScrollEnabled = true) }
                }
            }
            .launchIn(viewModelScope)

        readerPreferences.ocrOverlayEnabled().changes()
            .onEach { enabled ->
                if (!enabled) {
                    cancelOcrScan()
                } else {
                    getSelectedReaderPage()?.let { scanOcrPages(it) }
                }
            }
            .launchIn(viewModelScope)
        // SY <--
    }

    override fun onCleared() {
        val currentChapters = state.value.viewerChapters
        if (currentChapters != null) {
            currentChapters.unref()
            chapterToDownload?.let {
                downloadManager.addDownloadsToStartOfQueue(listOf(it))
            }
        }
    }

    /**
     * Called when the user pressed the back button and is going to leave the reader. Used to
     * trigger deletion of the downloaded chapters.
     */
    fun onActivityFinish() {
        trackMangaStats(null)
        deletePendingChapters()
    }

    /**
     * Whether this presenter is initialized yet.
     */
    fun needsInit(): Boolean {
        return manga == null
    }

    /**
     * Initializes this presenter with the given [mangaId] and [initialChapterId]. This method will
     * fetch the manga from the database and initialize the initial chapter.
     */
    suspend fun init(mangaId: Long, initialChapterId: Long /* SY --> */, page: Int?/* SY <-- */): Result<Boolean> {
        if (!needsInit()) return Result.success(true)
        return withIOContext {
            try {
                val manga = getManga.await(mangaId)
                if (manga != null) {
                    // SY -->
                    sourceManager.isInitialized.first { it }
                    eu.kanade.tachiyomi.util.KumahonTiming.readerStep("sources ready")
                    val source = sourceManager.getOrStub(manga.source)
                    val metadataSource = source.getMainSource<MetadataSource<*, *>>()
                    val metadata = if (metadataSource != null) {
                        getFlatMetadataById.await(mangaId)?.raise(metadataSource.metaClass)
                    } else {
                        null
                    }
                    val mergedReferences = emptyList<tachiyomi.domain.manga.model.MergedMangaReference>() // Trim 4: merged manga removed
                    val mergedManga: Map<Long, tachiyomi.domain.manga.model.Manga>? = null
                    val relativeTime = uiPreferences.relativeTime().get()
                    val autoScrollFreq = readerPreferences.autoscrollInterval().get()
                    // SY <--
                    val paceKey = eu.kanade.tachiyomi.data.pace.Pace.keyOf(mangaId)
                    val paceChapters = getChaptersByMangaId.await(mangaId, applyFilter = false).sortedWith(getChapterSort(manga, sortDescending = false))
                    isChapterSource = uiPreferences.chapterTitle(mangaId).get().isNotBlank()
                    volumeMap = eu.kanade.tachiyomi.ui.glass.title.readVolumes(uiPreferences.chapterVolumes(paceKey).get())
                    paceOrder = paceChapters.mapIndexed { i, c -> c.id to i }.toMap()
                    paceVolumes = paceChapters.mapNotNull { c -> eu.kanade.tachiyomi.ui.glass.title.GlassTitleState.volumeNumber(c)?.let { it to c.id } }.distinctBy { it.first }.toMap()
                    mutableState.update {
                        it.copy(
                            paceKey = paceKey,
                            manga = manga,
                            ocrSource = readerPreferences.ocrSource(manga.id).get(),
                            // SY -->
                            meta = metadata,
                            mergedManga = mergedManga,
                            dateRelativeTime = relativeTime,
                            ehAutoscrollFreq = if (autoScrollFreq == -1f) {
                                ""
                            } else {
                                autoScrollFreq.toString()
                            },
                            isAutoScrollEnabled = autoScrollFreq != -1f,
                            // SY <--
                        )
                    }
                    if (chapterId == -1L) chapterId = initialChapterId

                    val context = Injekt.get<Application>()
                    // val source = sourceManager.getOrStub(manga.source)
                    loader = ChapterLoader(
                        context = context,
                        downloadManager = downloadManager,
                        downloadProvider = downloadProvider,
                        manga = manga,
                        source = source,
                        // SY -->
                        sourceManager = sourceManager,
                        readerPrefs = readerPreferences,
                        mergedReferences = mergedReferences,
                        mergedManga = mergedManga,
                        // SY <--
                    )

                    val first = chapterList.first { chapterId == it.chapter.id }
                    eu.kanade.tachiyomi.util.KumahonTiming.readerStep("chapter list ready")
                    loadChapter(
                        loader!!,
                        first,
                        // SY -->
                        page,
                        // SY <--
                        hub = true,
                    )

                    val chapter = chapterList.first { chapterId == it.chapter.id }

                    Result.success(true)
                } else {
                    // Unlikely but okay
                    Result.success(false)
                }
            } catch (e: Throwable) {
                if (e is CancellationException) {
                    throw e
                }
                Result.failure(e)
            }
        }
    }

    // SY -->
    /**
     * The Glass volume list, read fresh each time it opens: every chapter (read ones too) with the live read / bookmark /
     * page of the chapters the reader holds, and the ids that are on the device. Call on IO.
     */
    suspend fun getAllChapters(): Pair<List<ReaderChapterItem>, Set<Long>> = withIOContext {
        val manga = manga ?: return@withIOContext emptyList<ReaderChapterItem>() to emptySet()
        val mangaList = state.value.mergedManga?.takeIf { it.isNotEmpty() } ?: mapOf(manga.id to manga)
        val currentId = getCurrentChapter()?.chapter?.id
        val live = (chapterList + chapterCache.values).associateBy { it.chapter.id }
        val items = loadAllChapters().map { c ->
            val l = live[c.id]?.chapter
            ReaderChapterItem(
                chapter = if (l != null) c.copy(read = l.read, bookmark = l.bookmark, lastPageRead = l.last_page_read.toLong()) else c,
                manga = mangaList[c.mangaId] ?: manga,
                isCurrent = c.id == currentId,
                dateFormat = UiPreferences.dateFormat(uiPreferences.dateFormat().get()),
            )
        }
        val tablet = items.filter {
            it.manga.isLocal() || downloadManager.isChapterDownloaded(
                it.chapter.name, it.chapter.scanlator, it.chapter.url, it.manga.ogTitle, it.manga.source,
            )
        }.mapTo(hashSetOf()) { it.chapter.id }
        items to tablet
    }

    fun getChapters(): List<ReaderChapterItem> {
        // KMK -->
        val manga = manga ?: return emptyList()
        val mangaList = state.value.mergedManga?.takeIf { it.isNotEmpty() } ?: mapOf(manga.id to manga)
        // KMK <--

        val currentChapter = getCurrentChapter()

        return chapterList.map {
            ReaderChapterItem(
                chapter = it.chapter.toDomainChapter()!!,
                // KMK -->
                manga = mangaList[it.chapter.manga_id] ?: manga,
                // KMK <--
                isCurrent = it.chapter.id == currentChapter?.chapter?.id,
                dateFormat = UiPreferences.dateFormat(uiPreferences.dateFormat().get()),
            )
        }
    }
    // SY <--

    /**
     * Loads the given [chapter] with this [loader] and updates the currently active chapters.
     * Callers must handle errors.
     */
    private suspend fun loadChapter(
        loader: ChapterLoader,
        chapter: ReaderChapter,
        // SY -->
        page: Int? = null,
        // SY <--
        hub: Boolean = false,
    ): ViewerChapters {
        loader.loadChapter(chapter /* SY --> */, page/* SY <-- */)
        if (hub && page == null) loader.applyHub(chapter)
        // the loader returns early for a chapter that is already loaded (a neighbour volume) and then never sets the
        // page asked for (a page bookmark): the viewer would open it where it was left
        if (page != null) chapter.requestedPage = page

        val chapterPos = chapterList.indexOf(chapter)
        withUIContext {
            pendingProof = chapter.pages?.getOrNull(chapter.requestedPage)?.takeIf { paceBlocks(it) }
            mutableState.update { it.copy(paceStop = pendingProof != null) }
        }
        val newChapters = if (chapterPos >= 0) {
            ViewerChapters(chapter, chapterList.getOrNull(chapterPos - 1), chapterList.getOrNull(chapterPos + 1))
        } else {
            // not in the reader's list (skipped read / filtered volume): its neighbours come from the full list
            val all = fullChapterList()
            val at = all.indexOfFirst { it.id == chapter.chapter.id }
            ViewerChapters(
                chapter,
                all.getOrNull(at - 1)?.takeIf { at > 0 }?.let(::resolveChapter),
                all.getOrNull(at + 1)?.takeIf { at >= 0 }?.let(::resolveChapter),
            )
        }

        withUIContext {
            mutableState.update {
                // Add new references first to avoid unnecessary recycling
                newChapters.ref()
                it.viewerChapters?.unref()

                chapterToDownload = cancelQueuedDownloads(newChapters.currChapter)
                it.copy(
                    viewerChapters = newChapters,
                    bookmarked = newChapters.currChapter.chapter.bookmark,
                )
            }
        }
        return newChapters
    }

    /**
     * Called when the user changed to the given [chapter] when changing pages from the viewer.
     * It's used only to set this chapter as active.
     */
    private fun loadNewChapter(chapter: ReaderChapter) {
        val loader = loader ?: return

        viewModelScope.launchIO {
            logcat { "Loading ${chapter.chapter.url}" }

            updateHistory()
            restartReadTimer()
            trackMangaStats(null)

            try {
                loadChapter(loader, chapter)

            } catch (e: Throwable) {
                if (e is CancellationException) {
                    throw e
                }
                logcat(LogPriority.ERROR, e)
            }
        }
    }

    /** [page] = the page index to open the volume on (a page bookmark); null = where it was left. */
    fun loadNewChapterFromDialog(chapter: Chapter, page: Int? = null) = loadChapterById(chapter.id, page)

    fun loadChapterById(id: Long?, page: Int? = null) {
        viewModelScope.launchIO {
            // a volume the reader's skip-read / filters left out of chapterList is loaded from the full list
            val newChapter = chapterList.firstOrNull { it.chapter.id == id }
                ?: fullChapterList().firstOrNull { it.id == id }?.let(::resolveChapter)
                ?: return@launchIO
            loadAdjacent(newChapter, page)
        }
    }

    /**
     * Called when the user is going to load the prev/next chapter through the toolbar buttons.
     */
    private suspend fun loadAdjacent(chapter: ReaderChapter, page: Int? = null) {
        val loader = loader ?: return

        logcat { "Loading adjacent ${chapter.chapter.url}" }

        mutableState.update { it.copy(isLoadingAdjacentChapter = true) }
        try {
            withIOContext {
                loadChapter(loader, chapter, page)
            }
        } catch (e: Throwable) {
            if (e is CancellationException) {
                throw e
            }
            logcat(LogPriority.ERROR, e)
        } finally {
            mutableState.update { it.copy(isLoadingAdjacentChapter = false) }
        }
    }

    /**
     * Called when the viewers decide it's a good time to preload a [chapter] and improve the UX so
     * that the user doesn't have to wait too long to continue reading.
     */
    suspend fun preload(chapter: ReaderChapter) {
        if (chapter.state is ReaderChapter.State.Loaded || chapter.state == ReaderChapter.State.Loading) {
            return
        }

        /*
         * This code is likely deprecated since once `chapter.pageLoader` is initialized with [HttpPageLoader],
         * it would set `chapter.state` to `Loading` or `Loaded` and return early already.
         */
        if (chapter.pageLoader?.isLocal == false) {
            val manga = state.value.mergedManga?.get(chapter.chapter.manga_id) ?: manga ?: return
            val dbChapter = chapter.chapter
            val isDownloaded = downloadManager.isChapterDownloaded(
                dbChapter.name,
                dbChapter.scanlator,
                dbChapter.url,
                // SY -->
                manga.ogTitle,
                // SY <--
                manga.source,
                skipCache = true,
            )
            if (isDownloaded) {
                chapter.state = ReaderChapter.State.Wait
            }
        }

        if (chapter.state != ReaderChapter.State.Wait && chapter.state !is ReaderChapter.State.Error) {
            return
        }

        val loader = loader ?: return
        try {
            logcat { "Preloading ${chapter.chapter.url}" }
            loader.loadChapter(chapter)
        } catch (e: Throwable) {
            if (e is CancellationException) {
                throw e
            }
            return
        }
        eventChannel.trySend(Event.ReloadViewerChapters)
    }

    fun onViewerLoaded(viewer: Viewer?) {
        mutableState.update {
            it.copy(viewer = viewer)
        }
        // Chimahon: Pre-initialize OCR resources if enabled
        if (viewer != null && isOcrEnabled()) {
            eventChannel.trySend(Event.InitializeOcrResources)
        }
    }

    /**
     * Called every time a page changes on the reader. Used to mark the flag of chapters being
     * read, update tracking services, enqueue downloaded chapter deletion, and updating the active chapter if this
     * [page]'s chapter is different from the currently active.
     */
    @Volatile
    private var paceOrder: Map<Long, Int> = emptyMap()

    @Volatile
    private var paceVolumes: Map<Int, Long> = emptyMap()

    fun paceOrderOf(chapterId: Long): Int = paceOrder[chapterId] ?: -1

    var isChapterSource = false
        private set
    private var volumeMap = emptyMap<Double, Int>()
    private val proofs = java.util.WeakHashMap<ReaderPage, MutableMap<Int, String?>>()
    private var pendingProof: ReaderPage? = null
    private val answered = mutableSetOf<Long>()
    private val newReads = mutableSetOf<Long>()
    private val pace get() = eu.kanade.tachiyomi.data.pace.Pace

    private fun verify(chapter: ReaderChapter, n: Int, local: Boolean): String? {
        val first = chapter.pages?.firstOrNull() ?: return null
        val cache = proofs.getOrPut(first) { mutableMapOf() }
        val index = if (local) -n else n
        if (!cache.containsKey(index)) {
            cache[index] = null
            viewModelScope.launch {
                val hash = kotlinx.coroutines.withContext(Dispatchers.IO) { chapter.proof(n, local) }
                if (hash != null && chapter.pages?.firstOrNull() === first && proofs[first] === cache) {
                    cache[index] = hash
                    val current = state.value
                    current.viewerChapters?.let { current.viewer?.setChapters(it) }
                    val target = pendingProof
                    if (target != null && target.chapter === current.currentChapter && !paceBlocks(target)) {
                        pendingProof = null
                        mutableState.update { it.copy(paceStop = false) }
                        current.viewer?.moveToPage(target)
                    }
                }
            }
        }
        return cache[index]
    }

    fun pauseVolume(id: Long, volume: Int, n: Int) {
        val key = state.value.paceKey ?: return
        val at = System.currentTimeMillis()
        val c = pace.of(key).volumePauseCadence(at, state.value.pausing) ?: return
        if (pace.reading.title(key).active(at).isNotEmpty()) return
        val chapters = state.value.viewerChapters ?: return
        val chapter = listOfNotNull(chapters.currChapter, chapters.prevChapter, chapters.nextChapter).firstOrNull { it.chapter.id == id } ?: return
        if (isChapterSource || n !in 1..(chapter.pages?.size ?: 0) || volume <= 0) return
        val first = chapter.pages?.firstOrNull() ?: return
        mutableState.update { it.copy(pausing = true) }
        viewModelScope.launch {
            try {
                val hash = kotlinx.coroutines.withContext(Dispatchers.IO) { chapter.proof(n) }
                if (chapter.pages?.firstOrNull() !== first) return@launch
                if (hash != null) proofs.getOrPut(first) { mutableMapOf() }[n] = hash
                val anchor = if (hash == null) kotlinx.coroutines.withContext(Dispatchers.IO) { chapter.proof(n, local = true) } else null
                if (anchor != null) proofs.getOrPut(first) { mutableMapOf() }[-n] = anchor
                pace.reading.pause(key, chimahon.anilist.Boundary(volume, n, hash), c, at = at, anchor = anchor)
            } finally {
                mutableState.update { it.copy(pausing = false) }
            }
        }
    }

    fun askAfter(chapter: ReaderChapter): Boolean {
        if (!isChapterSource) return false
        val id = state.value.paceKey ?: return false
        val s = pace.of(id)
        if (!s.on || s.cadence?.ready != true || s.locked(System.currentTimeMillis())) return false
        val ch = chapter.chapter.toDomainChapter() ?: return false
        val entry = Injekt.get<eu.kanade.tachiyomi.data.anilist.AniListLibrary>().get(id)
        val final = entry?.mediaStatus == "FINISHED" && entry.chapters?.toDouble() == ch.chapterNumber
        return !final && !ch.extra(volumeMap) && ch.id !in answered && (!ch.read || ch.id in newReads)
    }

    fun endChoice(pause: Boolean, next: Boolean) {
        val current = state.value
        val id = current.paceKey ?: return
        val ch = current.currentChapter?.chapter?.toDomainChapter() ?: return
        answered.add(ch.id)
        mutableState.update { it.copy(prompt = false) }
        if (pause) {
            val cadence = pace.of(id).cadence ?: return
            pace.reading.pause(id, ch.boundary(volumeMap, current.manga?.source ?: 0L), cadence)
        } else if (next) {
            viewModelScope.launch { loadNextChapter() }
        }
    }

    fun paceBlocks(page: ReaderPage): Boolean {
        val key = state.value.paceKey ?: return false
        val chapter = page.chapter.chapter
        val volume = chapter.toDomainChapter()?.let { eu.kanade.tachiyomi.ui.glass.title.GlassTitleState.volumeNumber(it) }
        val id = chapter.id ?: -1L
        val now = System.currentTimeMillis()
        val reading = pace.reading
        for (pause in reading.title(key).active(now)) {
            val b = pause.limit
            val allowed = if (isChapterSource) {
                val ch = chapter.toDomainChapter() ?: return true
                val number = Math.round(ch.chapterNumber * 1000) / 1000.0
                b.allowsChapter(number.toString(), volumeMap[number], ch.extra(volumeMap))
            } else {
                val local = b.prefix == null
                if (local && volume == b.volume && !pace.reading.hasAnchor(pause)) return true
                val hash = if (volume == b.volume && b.chapter == null && b.page > 0) verify(page.chapter, b.page, local) else null
                b.allowsVolume(volume, page.number, hash, local && pace.reading.original(pause, hash))
            }
            if (!allowed) return true
        }
        return chimahon.anilist.PaceLogic.blocked(eu.kanade.tachiyomi.data.pace.Pace.of(key), System.currentTimeMillis(), id, volume, paceOrderOf(id), state.value.manga?.id ?: 0L, page.number)
    }

    fun recheckLimit() {
        val current = state.value
        val chapters = current.viewerChapters ?: return
        val target = chapters.currChapter.pages?.getOrNull((current.currentPage - 1).coerceAtLeast(0))
        val stop = target != null && paceBlocks(target)
        pendingProof = target?.takeIf { stop }
        mutableState.update { it.copy(paceStop = stop) }
        current.viewer?.setChapters(chapters)
    }

    suspend fun watchEdition(chapter: ReaderChapter) {
        val archive = chapter.pageLoader as? eu.kanade.tachiyomi.ui.reader.loader.ArchivePageLoader ?: return
        while (state.value.currentChapter === chapter) {
            kotlinx.coroutines.delay(2000)
            if (!kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { archive.unchanged() }.getOrDefault(false) }) {
                chapter.pages?.firstOrNull()?.let { proofs.remove(it) }
                recheckLimit()
                return
            }
        }
    }

    fun paceTarget(): Pair<Long, Int?>? {
        val s = eu.kanade.tachiyomi.data.pace.Pace.of(state.value.paceKey ?: return null)
        val bound = s.pauses.filter { it.until > System.currentTimeMillis() && it.limit.page > 0 }
            .minWithOrNull(compareBy({ it.limit.volume }, { it.limit.page }))?.limit
        if (bound != null && !isChapterSource) return paceVolumes[bound.volume]?.let { it to (bound.page - 1) }
        val byVolume = paceVolumes[s.markVolume]
        val exact = when {
            s.markChapter in paceOrder -> s.markChapter
            byVolume != null -> byVolume
            else -> null
        }
        if (exact != null) return exact to s.markPage - 1
        val sameManga = state.value.manga?.id == s.markManga
        val before = (if (sameManga) paceOrder.filterValues { it <= s.markOrder }.maxByOrNull { it.value }?.key else null)
            ?: paceVolumes.filterKeys { it <= s.markVolume }.maxByOrNull { it.key }?.value
            ?: return null
        return before to null
    }

    fun paceStop() {
        val chapter = state.value.currentChapter
        if (chapter != null && askAfter(chapter)) mutableState.update { it.copy(prompt = true) }
        else mutableState.update { it.copy(paceStop = true) }
    }

    fun onPageSelected(page: ReaderPage, currentPageText: String /* SY --> */, hasExtraPage: Boolean /* SY <-- */) {
        // InsertPage doesn't change page progress
        if (page is InsertPage) {
            return
        }

        // SY -->
        val paceStop = paceBlocks(page)
        mutableState.update { it.copy(currentPageText = currentPageText, currentPageChapterId = page.chapter.chapter.id ?: -1L, paceStop = paceStop) }
        hayaiShown = page.chapter.chapter.id?.let { it to page.index }
        textShown = listOfNotNull(page, page.chapter.pages?.getOrNull(page.index + 1)?.takeIf { hasExtraPage })
        showHayaiState()
        // SY <--
        if (paceStop) return

        val selectedChapter = page.chapter
        if (isChapterSource && !incognitoMode) {
            if (!selectedChapter.chapter.read) selectedChapter.chapter.id?.let { newReads.add(it) }
            val key = state.value.paceKey
            val n = selectedChapter.chapter.chapter_number.toString().removeSuffix(".0")
            val label = "Ch. $n · p. ${page.number}"
            if (key != null && pace.reading.title(key).position != label) {
                pace.reading.position(key, label)
            }
        }
        val pages = selectedChapter.pages ?: return

        // Save last page read and mark as read if needed
        viewModelScope.launchNonCancellable {
            updateChapterProgress(selectedChapter, page/* SY --> */, hasExtraPage/* SY <-- */)
        }

        trackMangaStats(page)
        recordReadingPage(page)

        if (selectedChapter != getCurrentChapter()) {
            logcat { "Setting ${selectedChapter.chapter.url} as active" }
            loadNewChapter(selectedChapter)
        }

        val inDownloadRange = page.number.toDouble() / pages.size > 0.25
        if (inDownloadRange) {
            downloadNextChapters()
        }

        if (isOcrEnabled()) scanOcrPages(page)

        eventChannel.trySend(Event.PageChanged)
    }

    private var lastReadingPage: ReaderPage? = null

    private fun recordReadingPage(page: ReaderPage) {
        val manga = manga ?: return
        if (incognitoMode) return
        val chapterId = page.chapter.chapter.id ?: return
        lastReadingPage = page
        val key = OcrCacheKey(chapterId, page.index, state.value.ocrSource)
        mihon.feature.stats.capture.ReadingRecorder.page(manga.id, manga.title, chapterId, page.index) {
            ocrCache.get(key)?.joinToString("") { it.fullText }.orEmpty()
        }
    }

    fun recordReadingResume() {
        lastReadingPage?.let(::recordReadingPage)
        val key = state.value.paceKey ?: return
        if (!isChapterSource && pace.reading.title(key).active(System.currentTimeMillis()).isNotEmpty()) {
            proofs.clear()
            recheckLimit()
        }
    }

    fun recordReadingPause() {
        if (manga != null && !incognitoMode) mihon.feature.stats.capture.ReadingRecorder.pause()
    }

    private fun downloadNextChapters() {
        if (downloadAheadAmount == 0) return
        val manga = manga ?: return

        // Only download ahead if current + next chapter is already downloaded too to avoid jank
        if (getCurrentChapter()?.pageLoader !is DownloadPageLoader) return
        val nextChapter = state.value.viewerChapters?.nextChapter?.chapter ?: return

        // KMK -->
        val mangas = state.value.mergedManga ?: mapOf(manga.id to manga)
        val nextChapterManga = mangas[nextChapter.manga_id] ?: return
        // KMK <--

        viewModelScope.launchIO {
            val isNextChapterDownloaded = downloadManager.isChapterDownloaded(
                nextChapter.name,
                nextChapter.scanlator,
                nextChapter.url,
                // KMK -->
                nextChapterManga.ogTitle,
                nextChapterManga.source,
                // KMK <--
            )
            if (!isNextChapterDownloaded) return@launchIO

            val chaptersToDownload = getNextChapters.await(manga.id, nextChapter.id!!).run {
                if (readerPreferences.skipDupe().get()) {
                    removeDuplicates(nextChapter.toDomainChapter()!!)
                } else {
                    this
                }
            }.take(downloadAheadAmount)

            // KMK -->
            chaptersToDownload.groupBy { it.mangaId }.forEach { (mangaId, chapters) ->
                val chapterManga = mangas[mangaId] ?: return@forEach
                downloadManager.downloadChapters(
                    chapterManga,
                    chapters,
                )
            }
            // KMK <--
        }
    }

    /**
     * Removes [currentChapter] from download queue
     * if setting is enabled and [currentChapter] is queued for download
     */
    private fun cancelQueuedDownloads(currentChapter: ReaderChapter): Download? {
        return downloadManager.getQueuedDownloadOrNull(currentChapter.chapter.id!!)?.also {
            downloadManager.cancelQueuedDownloads(listOf(it))
        }
    }

    /**
     * Determines if deleting option is enabled and nth to last chapter actually exists.
     * If both conditions are satisfied enqueues chapter for delete.
     *
     * This deletes chapters from reading list (filtered, unduplicated if any set).
     *
     * @param currentChapter current chapter, which is going to be marked as read.
     */
    private fun deleteChapterIfNeeded(currentChapter: ReaderChapter) {
        val removeAfterReadSlots = downloadPreferences.removeAfterReadSlots().get()
        if (removeAfterReadSlots == -1) return

        // Determine which chapter should be deleted and enqueue
        val currentChapterPosition = chapterList.indexOf(currentChapter)
        val chapterToDelete = chapterList.getOrNull(currentChapterPosition - removeAfterReadSlots)

        // If chapter is completely read, no need to download it
        chapterToDownload = null

        if (chapterToDelete != null) {
            enqueueDeleteReadChapters(chapterToDelete)
        }
    }

    // KMK -->
    /**
     * Deletes duplicate chapters when `removeAfterReadSlots` = "Last read chapter" (0).
     *
     * Ignore the case where `removeAfterReadSlots` > 0 while `skipDupe` = true as we don't know
     * where the chapters to be deleted are in the filtered [chapterList].
     *
     * For the case where `skipDupe` = false, chapters at should be deleted normally by [deleteChapterIfNeeded]
     * based on the `removeAfterReadSlots` offset while the user is reading sequentially.
     */
    private fun deleteDupChapterIfNeeded(chapterToDelete: ReaderChapter) {
        val removeAfterReadSlots = downloadPreferences.removeAfterReadSlots().get()
        if (removeAfterReadSlots != 0) return
        enqueueDeleteReadChapters(chapterToDelete)
    }
    // KMK <--

    /**
     * Saves the chapter progress (last read page and whether it's read)
     * if incognito mode isn't on.
     */
    private suspend fun updateChapterProgress(
        readerChapter: ReaderChapter,
        page: Page,
        // SY -->
        hasExtraPage: Boolean,
        // SY <--
    ) {
        val pageIndex = page.index

        mutableState.update {
            it.copy(currentPage = pageIndex + 1)
        }
        readerChapter.requestedPage = pageIndex
        chapterPageIndex = pageIndex
        readerChapter.fromHub?.let {
            readerChapter.fromHub = null
            if (it == pageIndex) eventChannel.trySend(Event.FromPc(pageIndex + 1))
        }

        if (!incognitoMode && page.status !is Page.State.Error) {
            readerChapter.chapter.last_page_read = pageIndex

            if (readerChapter.pages?.lastIndex == pageIndex ||
                // SY -->
                (hasExtraPage && readerChapter.pages?.lastIndex?.minus(1) == page.index)
                // SY <--
            ) {
                updateChapterProgressOnComplete(readerChapter)
            }

            updateChapter.await(
                ChapterUpdate(
                    id = readerChapter.chapter.id!!,
                    read = readerChapter.chapter.read,
                    lastPageRead = readerChapter.chapter.last_page_read.toLong(),
                ),
            )
            manga?.let {
                eu.kanade.tachiyomi.data.sync.ChapterSync.turned(
                    it.id,
                    readerChapter.chapter.chapter_number.toDouble(),
                    readerChapter.chapter.last_page_read,
                    readerChapter.chapter.read,
                )
            }
        }
    }

    private suspend fun updateChapterProgressOnComplete(readerChapter: ReaderChapter) {
        readerChapter.chapter.read = true
        // SY -->
        if (manga?.isEhBasedManga() == true) {
            viewModelScope.launchNonCancellable {
                val chapterUpdates = unfilteredChapterList
                    .filter { it.sourceOrder > readerChapter.chapter.source_order }
                    .map { chapter ->
                        ChapterUpdate(id = chapter.id, read = true)
                    }
                updateChapter.awaitAll(chapterUpdates)
            }
        }
        // SY <--

        if ((state.value.paceKey ?: 0L) <= 0L) updateTrackChapterRead(readerChapter)
        deleteChapterIfNeeded(readerChapter)

        val markDuplicateAsRead = libraryPreferences.markDuplicateReadChapterAsRead().get()
            .contains(LibraryPreferences.MARK_DUPLICATE_CHAPTER_READ_EXISTING)
        if (!markDuplicateAsRead) return

        val duplicateUnreadChapters = unfilteredChapterList
            .mapNotNull { chapter ->
                if (
                    !chapter.read &&
                    chapter.isRecognizedNumber &&
                    chapter.chapterNumber.toFloat() == readerChapter.chapter.chapter_number
                ) {
                    ChapterUpdate(id = chapter.id, read = true)
                        // KMK -->
                        .also { deleteDupChapterIfNeeded(ReaderChapter(chapter.copy(read = true))) }
                    // KMK <--
                } else {
                    null
                }
            }
        updateChapter.awaitAll(duplicateUnreadChapters)
    }

    fun restartReadTimer() {
        chapterReadStartTime = Instant.now().toEpochMilli()
    }

    /**
     * Saves the chapter last read history if incognito mode isn't on.
     */
    suspend fun updateHistory() {
        getCurrentChapter()?.let { readerChapter ->
            if (incognitoMode) return@let

            val chapterId = readerChapter.chapter.id!!
            val endTime = Date()
            val sessionReadDuration = chapterReadStartTime?.let { endTime.time - it } ?: 0

            if (sessionReadDuration > 0) {
                upsertHistory.await(HistoryUpdate(chapterId, endTime, sessionReadDuration))
                historyRepository.insertSession(ReadingSession(0, chapterId, endTime, sessionReadDuration))
            }
            chapterReadStartTime = null
        }
    }

    /**
     * Called from the activity to load and set the next chapter as active.
     */
    suspend fun loadNextChapter() {
        val current = state.value.currentChapter
        if (current != null && askAfter(current) && (state.value.currentPage >= (current.pages?.size ?: Int.MAX_VALUE) || current.chapter.read)) {
            paceStop()
            return
        }
        val nextChapter = state.value.viewerChapters?.nextChapter ?: return
        loadAdjacent(nextChapter)
    }

    /**
     * Called from the activity to load and set the previous chapter as active.
     */
    suspend fun loadPreviousChapter() {
        val prevChapter = state.value.viewerChapters?.prevChapter ?: return
        loadAdjacent(prevChapter)
    }

    /**
     * Returns the currently active chapter.
     */
    private fun getCurrentChapter(): ReaderChapter? {
        return state.value.currentChapter
    }

    fun getSource() = manga?.source?.let { sourceManager.getOrStub(it) } as? HttpSource

    fun getChapterUrl(): String? {
        val sChapter = getCurrentChapter()?.chapter ?: return null
        val source = if (manga?.source == MERGED_SOURCE_ID) {
            state.value.mergedManga?.get(sChapter.manga_id)?.source?.let { sourceId ->
                sourceManager.getOrStub(sourceId) as? HttpSource
            }
        } else {
            getSource()
        } ?: return null

        return try {
            source.getChapterUrl(sChapter)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            null
        }
    }

    /**
     * Bookmarks the currently active chapter.
     */
    fun toggleChapterBookmark() {
        val chapter = getCurrentChapter()?.chapter ?: return
        val bookmarked = !chapter.bookmark
        chapter.bookmark = bookmarked

        viewModelScope.launchNonCancellable {
            updateChapter.await(
                ChapterUpdate(
                    id = chapter.id!!,
                    bookmark = bookmarked,
                ),
            )
        }

        mutableState.update {
            it.copy(
                bookmarked = bookmarked,
            )
        }
    }

    // SY -->
    fun toggleBookmark(chapterId: Long, bookmarked: Boolean) {
        // a volume opened from the Glass list may not be in chapterList: the database write still happens
        (chapterList.find { it.chapter.id == chapterId } ?: chapterCache[chapterId])?.chapter?.bookmark = bookmarked
        viewModelScope.launchNonCancellable {
            updateChapter.await(
                ChapterUpdate(
                    id = chapterId,
                    bookmark = bookmarked,
                ),
            )
        }
    }
    // SY <--

    /**
     * Returns the viewer position used by this manga or the default one.
     */
    fun getMangaReadingMode(resolveDefault: Boolean = true): Int {
        // Trim 2: only paged right-to-left exists; a stored webtoon / L2R / vertical value reads as R2L
        val manga = manga ?: return ReadingMode.RIGHT_TO_LEFT.flagValue
        val readingMode = ReadingMode.fromPreference(manga.readingMode.toInt())
        return if (resolveDefault || readingMode != ReadingMode.DEFAULT) {
            ReadingMode.RIGHT_TO_LEFT.flagValue
        } else {
            ReadingMode.DEFAULT.flagValue
        }
    }

    /**
     * Updates the viewer position for the open manga.
     */
    fun setMangaReadingMode(readingMode: ReadingMode) {
        val manga = manga ?: return
        runBlocking(Dispatchers.IO) {
            setMangaViewerFlags.awaitSetReadingMode(manga.id, readingMode.flagValue.toLong())
            val currChapters = state.value.viewerChapters
            if (currChapters != null) {
                // Save current page
                val currChapter = currChapters.currChapter
                currChapter.requestedPage = currChapter.chapter.last_page_read

                mutableState.update {
                    it.copy(
                        manga = getManga.await(manga.id),
                        viewerChapters = currChapters,
                    )
                }
                eventChannel.send(Event.ReloadViewerChapters)
            }
        }
    }

    /**
     * Returns the orientation type used by this manga or the default one.
     */
    fun getMangaOrientation(resolveDefault: Boolean = true): Int {
        val default = readerPreferences.defaultOrientationType().get()
        val orientation = ReaderOrientation.fromPreference(manga?.readerOrientation?.toInt())
        return when {
            resolveDefault && orientation == ReaderOrientation.DEFAULT -> default
            else -> manga?.readerOrientation?.toInt() ?: default
        }
    }

    /**
     * Updates the orientation type for the open manga.
     */
    fun setMangaOrientationType(orientation: ReaderOrientation) {
        val manga = manga ?: return
        viewModelScope.launchIO {
            setMangaViewerFlags.awaitSetOrientation(manga.id, orientation.flagValue.toLong())
            val currChapters = state.value.viewerChapters
            if (currChapters != null) {
                // Save current page
                val currChapter = currChapters.currChapter
                currChapter.requestedPage = currChapter.chapter.last_page_read

                mutableState.update {
                    it.copy(
                        manga = getManga.await(manga.id),
                        viewerChapters = currChapters,
                    )
                }
                eventChannel.send(Event.SetOrientation(getMangaOrientation()))
                eventChannel.send(Event.ReloadViewerChapters)
            }
        }
    }

    // SY -->
    fun toggleCropBorders(): Boolean {
        return readerPreferences.cropBorders().toggle()
    }
    // SY <--

    /**
     * Generate a filename for the given [manga] and [page]
     */
    private fun generateFilename(
        manga: Manga,
        page: ReaderPage,
    ): String {
        val chapter = page.chapter.chapter
        val filenameSuffix = " - ${page.number}"
        return DiskUtil.buildValidFilename(
            "${manga.title} - ${chapter.name}",
            MAX_FILE_NAME_BYTES - filenameSuffix.byteSize(),
        ) + filenameSuffix
    }

    fun showMenus(visible: Boolean) {
        mutableState.update { it.copy(menuVisible = visible) }
    }

    // SY -->
    fun showEhUtils(visible: Boolean) {
        mutableState.update { it.copy(ehUtilsVisible = visible) }
    }

    fun setIndexChapterToShift(index: Long?) {
        mutableState.update { it.copy(indexChapterToShift = index) }
    }

    fun setIndexPageToShift(index: Int?) {
        mutableState.update { it.copy(indexPageToShift = index) }
    }

    fun openChapterListDialog() {
        mutableState.update { it.copy(dialog = Dialog.ChapterList) }
    }

    fun openOcrSourceDialog() {
        mutableState.update { it.copy(dialog = Dialog.OcrSource) }
    }

    fun openMangaStatsSheet() {
        if (state.value.dialog != null) closeDialog()
        showMangaStats = true
        refreshMangaStatsEstimate()
    }

    fun closeMangaStatsSheet() {
        showMangaStats = false
    }

    fun toggleMangaStatsTracking() {
        mangaStatsTracking = !mangaStatsTracking
    }

    fun setDoublePages(doublePages: Boolean) {
        mutableState.update { it.copy(doublePages = doublePages) }
    }

    fun openAutoScrollHelpDialog() {
        mutableState.update { it.copy(dialog = Dialog.AutoScrollHelp) }
    }

    fun openBoostPageHelp() {
        mutableState.update { it.copy(dialog = Dialog.BoostPageHelp) }
    }

    fun openRetryAllHelp() {
        mutableState.update { it.copy(dialog = Dialog.RetryAllHelp) }
    }

    fun toggleAutoScroll(enabled: Boolean) {
        mutableState.update { it.copy(autoScroll = enabled) }
    }

    fun setAutoScrollFrequency(frequency: String) {
        mutableState.update { it.copy(ehAutoscrollFreq = frequency) }
    }
    // SY <--

    // Chimahon: OCR methods
    fun isOcrEnabled(): Boolean = readerPreferences.ocrOverlayEnabled().get() && isOcrAllowedForCurrentManga()

    fun isOcrAllowedForCurrentManga(): Boolean {
        val manga = manga ?: return true
        val source = sourceManager.getOrStub(manga.source)
        if (source.isLocal()) return true

        val profile = dictionaryPreferences.profileResolver.resolve(
            mangaId = manga.id,
            sourceId = manga.source,
            sourceLang = source.lang,
        )

        return isOcrAllowedForLanguage(source.lang, profile.languageCode)
    }

    fun isOcrOutlineVisible(): Boolean = readerPreferences.ocrOutlineVisible().get()

    fun getOcrBoxScaleX(): Float = dictionaryPreferences.ocrBoxScaleX().get()

    fun getOcrBoxScaleY(): Float = dictionaryPreferences.ocrBoxScaleY().get()

    fun getOcrBoxOpacity(): Float = dictionaryPreferences.ocrBoxOpacity().get()

    fun setOcrSource(source: ReaderOcrSource): Boolean {
        val manga = manga ?: return false
        if (state.value.ocrSource == source) return false

        readerPreferences.ocrSource(manga.id).set(source)
        cancelOcrScan()
        mutableState.update { it.copy(ocrSource = source) }
        return true
    }

    fun toggleOcrEnabled(caller: String): Boolean {
        val pref = readerPreferences.ocrOverlayEnabled()
        val enabled = !pref.get()
        if (enabled && !isOcrAllowedForCurrentManga()) {
            logcat.logcat("KumahonOcr", LogPriority.INFO) { "OCR overlay pref written: false (not allowed for this manga) caller=$caller" }
            cancelOcrScan()
            pref.set(false)
            return false
        }
        logcat.logcat("KumahonOcr", LogPriority.INFO) { "OCR overlay pref written: $enabled caller=$caller" }
        pref.set(enabled)
        if (!enabled) {
            cancelOcrScan()
        }
        return enabled
    }

    fun runOcrForChapter(chapter: Chapter) {
        val manga = this.manga ?: return
        viewModelScope.launch {
            downloadManager.downloadChaptersWithOcr(manga, listOf(chapter))
        }
    }

    fun deleteOcrForChapter(chapter: Chapter) {
        val manga = this.manga ?: return
        viewModelScope.launchIO {
            ocrManager.deleteOcrForChapter(manga, chapter)
        }
    }

    fun showLoadingDialog() {
        mutableState.update { it.copy(dialog = Dialog.Loading) }
    }

    fun openReadingModeSelectDialog() {
        mutableState.update { it.copy(dialog = Dialog.ReadingModeSelect) }
    }

    fun openOrientationModeSelectDialog() {
        mutableState.update { it.copy(dialog = Dialog.OrientationModeSelect) }
    }

    fun openPageDialog(page: ReaderPage/* SY --> */, extraPage: ReaderPage? = null/* SY <-- */, bubbleText: String? = null) {
        mutableState.update { it.copy(dialog = Dialog.PageActions(page, extraPage, bubbleText)) }
    }

    fun openSettingsDialog() {
        mutableState.update { it.copy(dialog = Dialog.Settings) }
    }

    fun closeDialog() {
        mutableState.update { it.copy(dialog = null) }
    }

    fun setBrightnessOverlayValue(value: Int) {
        mutableState.update { it.copy(brightnessOverlayValue = value) }
    }

    /**
     * Saves the image of the selected page on the pictures directory and notifies the UI of the result.
     * There's also a notification to allow sharing the image somewhere else or deleting it.
     */
    // KMK -->
    // Get current page bitmap for crop/full screenshot (same pattern as saveImage)
    fun getCurrentPageBitmap(sourcePage: ReaderPage? = null): Bitmap? {
        val viewer = state.value.viewer ?: return null

        val readerPage = sourcePage ?: when (viewer) {
            is PagerViewer -> viewer.currentPage as? ReaderPage
            else -> null
        }

        if (readerPage == null || readerPage.status != Page.State.Ready) return null

        return try {
            readerPage.stream?.invoke()?.use { inputStream ->
                val bytes = inputStream.readBytes()
                if (bytes.isNotEmpty()) {
                    OcrBitmapDecoder.decode(bytes)
                } else {
                    null
                }
            } ?: null
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to decode page image" }
            null
        }
    }
    // KMK <--

    private class PageFile(val open: () -> java.io.InputStream, val upscaled: Pair<Int, Int>?) {
        val size get() = upscaled?.let { (w, h) -> "$w × $h" }
    }

    private suspend fun sharpFile(page: ReaderPage): PageFile {
        val bytes = page.stream!!().use { it.readBytes() }
        val sharp = PageUpscaler.export(Injekt.get<Application>(), okio.Buffer().write(bytes))
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        sharp?.let { android.graphics.BitmapFactory.decodeFile(it.path, bounds) }
        return if (sharp != null && bounds.outWidth > 0) {
            PageFile({ sharp.inputStream() }, bounds.outWidth to bounds.outHeight)
        } else {
            PageFile({ bytes.inputStream() }, null)
        }
    }

    private suspend fun <T> making(block: suspend () -> T): T {
        mutableState.update { it.copy(makingPages = it.makingPages + 1) }
        try {
            return block()
        } finally {
            mutableState.update { it.copy(makingPages = it.makingPages - 1) }
        }
    }

    fun saveImage(useExtraPage: Boolean) {
        // SY -->
        val page = if (useExtraPage) {
            (state.value.dialog as? Dialog.PageActions)?.extraPage
        } else {
            (state.value.dialog as? Dialog.PageActions)?.page
        }
        // SY <--
        if (page?.status != Page.State.Ready) return
        val manga = manga ?: return

        val context = Injekt.get<Application>()
        val notifier = SaveImageNotifier(context)
        notifier.onClear()

        val filename = generateFilename(manga, page)

        // Pictures directory.
        val relativePath = if (readerPreferences.folderPerManga().get()) {
            DiskUtil.buildValidFilename(manga.title)
        } else {
            ""
        }

        // Copy file in background.
        viewModelScope.launchNonCancellable {
            try {
                val (uri, size) = making {
                    val file = sharpFile(page)
                    imageSaver.save(
                        image = Image.Page(
                            inputStream = file.open,
                            name = filename,
                            location = Location.Pictures.create(relativePath),
                        ),
                    ) to file.size
                }
                withUIContext {
                    notifier.onComplete(uri, savedText(context, size))
                    eventChannel.send(Event.SavedImage(SaveImageResult.Success(uri, size)))
                }
            } catch (e: Throwable) {
                notifier.onError(e.message)
                eventChannel.send(Event.SavedImage(SaveImageResult.Error(e)))
            }
        }
    }

    // SY -->
    fun saveImages() {
        // The long-press panel puts the pressed page first; stitching needs the spread in reading order.
        val (firstPage, secondPage) = (state.value.dialog as? Dialog.PageActions ?: return).inSpreadOrder()
        val viewer = state.value.viewer as? PagerViewer ?: return
        val isLTR = (viewer !is R2LPagerViewer) xor (viewer.config.invertDoublePages)
        val bg = viewer.config.pageCanvasColor

        if (firstPage.status != Page.State.Ready) return
        if (secondPage?.status != Page.State.Ready) return

        val manga = manga ?: return

        val context = Injekt.get<Application>()
        val notifier = SaveImageNotifier(context)
        notifier.onClear()

        // Copy file in background.
        viewModelScope.launchNonCancellable {
            try {
                val (uri, size) = making {
                    saveImages(
                        page1 = firstPage,
                        page2 = secondPage,
                        isLTR = isLTR,
                        bg = bg,
                        location = Location.Pictures.create(DiskUtil.buildValidFilename(manga.title)),
                        manga = manga,
                    )
                }
                eventChannel.send(Event.SavedImage(SaveImageResult.Success(uri, size)))
            } catch (e: Throwable) {
                notifier.onError(e.message)
                eventChannel.send(Event.SavedImage(SaveImageResult.Error(e)))
            }
        }
    }

    private suspend fun saveImages(
        page1: ReaderPage,
        page2: ReaderPage,
        isLTR: Boolean,
        @ColorInt bg: Int,
        location: Location,
        manga: Manga,
    ): Pair<Uri, String?> {
        val sharp = listOf(sharpFile(page1), sharpFile(page2))
        val files = if (sharp.all { it.upscaled != null }) sharp else listOf(page1, page2).map { PageFile(it.stream!!, null) }
        files.forEach { ImageUtil.findImageType(it.open) ?: throw Exception("Not an image") }
        val imageBitmap = ImageDecoder.newInstance(files[0].open())?.decode()!!
        val imageBitmap2 = ImageDecoder.newInstance(files[1].open())?.decode()!!
        val size = if (files === sharp) "${imageBitmap.width + imageBitmap2.width} × ${maxOf(imageBitmap.height, imageBitmap2.height)}" else null

        val chapter = page1.chapter.chapter

        // Build destination file.
        val filenameSuffix = " - ${page1.number}-${page2.number}"
        val filename = DiskUtil.buildValidFilename(
            "${manga.title} - ${chapter.name}",
            MAX_FILE_NAME_BYTES - filenameSuffix.byteSize(),
        ) + filenameSuffix

        val merged = ImageUtil.mergeBitmaps(imageBitmap, imageBitmap2, isLTR, 0, bg, format = android.graphics.Bitmap.CompressFormat.PNG)
        imageBitmap.recycle()
        imageBitmap2.recycle()
        return imageSaver.save(
            image = Image.Page(
                inputStream = { merged.peek().inputStream() },
                name = filename,
                location = location,
            ),
        ) to size
    }
    // SY <--

    /**
     * Shares the image of the selected page and notifies the UI with the path of the file to share.
     * The image must be first copied to the internal partition because there are many possible
     * formats it can come from, like a zipped chapter, in which case it's not possible to directly
     * get a path to the file and it has to be decompressed somewhere first. Only the last shared
     * image will be kept so it won't be taking lots of internal disk space.
     */
    fun shareImage(
        copyToClipboard: Boolean,
        // SY -->
        useExtraPage: Boolean,
        // SY <--
    ) {
        // SY -->
        val page = if (useExtraPage) {
            (state.value.dialog as? Dialog.PageActions)?.extraPage
        } else {
            (state.value.dialog as? Dialog.PageActions)?.page
        }
        // SY <--
        if (page?.status != Page.State.Ready) return
        val manga = manga ?: return

        val context = Injekt.get<Application>()
        val destDir = context.cacheImageDir

        val filename = generateFilename(manga, page)

        viewModelScope.launchNonCancellable {
            try {
                val (uri, size) = making {
                    val file = sharpFile(page)
                    destDir.deleteRecursively()
                    imageSaver.save(
                        image = Image.Page(
                            inputStream = file.open,
                            name = filename,
                            location = Location.Cache,
                        ),
                    ) to file.size
                }
                eventChannel.send(if (copyToClipboard) Event.CopyImage(uri, size) else Event.ShareImage(uri, page, size = size))
            } catch (e: Throwable) {
                logcat(LogPriority.ERROR, e)
                eventChannel.send(Event.SavedImage(SaveImageResult.Error(e)))
            }
        }
    }

    // SY -->
    fun shareImages(copyToClipboard: Boolean) {
        // The long-press panel puts the pressed page first; stitching needs the spread in reading order.
        val (firstPage, secondPage) = (state.value.dialog as? Dialog.PageActions ?: return).inSpreadOrder()
        val viewer = state.value.viewer as? PagerViewer ?: return
        val isLTR = (viewer !is R2LPagerViewer) xor (viewer.config.invertDoublePages)
        val bg = viewer.config.pageCanvasColor

        if (firstPage.status != Page.State.Ready) return
        if (secondPage?.status != Page.State.Ready) return
        val manga = manga ?: return

        val context = Injekt.get<Application>()
        val destDir = context.cacheImageDir

        viewModelScope.launchNonCancellable {
            try {
                destDir.deleteRecursively()
                val (uri, size) = making {
                    saveImages(
                        page1 = firstPage,
                        page2 = secondPage,
                        isLTR = isLTR,
                        bg = bg,
                        location = Location.Cache,
                        manga = manga,
                    )
                }
                eventChannel.send(if (copyToClipboard) Event.CopyImage(uri, size) else Event.ShareImage(uri, firstPage, secondPage, size))
            } catch (e: Throwable) {
                logcat(LogPriority.ERROR, e)
                eventChannel.send(Event.SavedImage(SaveImageResult.Error(e)))
            }
        }
    }
    // SY <--

    /**
     * Sets the image of the selected page as cover and notifies the UI of the result.
     */
    fun setAsCover(useExtraPage: Boolean) {
        // SY -->
        val page = if (useExtraPage) {
            (state.value.dialog as? Dialog.PageActions)?.extraPage
        } else {
            (state.value.dialog as? Dialog.PageActions)?.page
        }
        // SY <--
        if (page?.status != Page.State.Ready) return
        val manga = manga ?: return
        val stream = page.stream ?: return

        viewModelScope.launchNonCancellable {
            val result = try {
                manga.editCover(Injekt.get(), stream())
                if (manga.isLocal() || manga.favorite) {
                    SetAsCoverResult.Success
                } else {
                    SetAsCoverResult.AddToLibraryFirst
                }
            } catch (_: Exception) {
                SetAsCoverResult.Error
            }
            eventChannel.send(Event.SetCoverResult(result))
        }
    }

    enum class SetAsCoverResult {
        Success,
        AddToLibraryFirst,
        Error,
    }

    sealed interface SaveImageResult {
        class Success(val uri: Uri, val upscaled: String?) : SaveImageResult
        class Error(val error: Throwable) : SaveImageResult
    }

    /**
     * Starts the service that updates the last chapter read in sync services. This operation
     * will run in a background thread and errors are ignored.
     */
    private fun updateTrackChapterRead(readerChapter: ReaderChapter) {
        if (incognitoMode) return
        if (!trackPreferences.autoUpdateTrack().get()) return

        val manga = manga ?: return
        val context = Injekt.get<Application>()

        viewModelScope.launchNonCancellable {
            trackChapter.await(context, manga.id, readerChapter.chapter.chapter_number.toDouble())
        }
    }

    /**
     * Enqueues this [chapter] to be deleted when [deletePendingChapters] is called. The download
     * manager handles persisting it across process deaths.
     */
    private fun enqueueDeleteReadChapters(chapter: ReaderChapter) {
        if (!chapter.chapter.read) return
        val mergedManga = state.value.mergedManga
        // SY -->
        val manga = if (mergedManga.isNullOrEmpty()) {
            manga
        } else {
            mergedManga[chapter.chapter.manga_id]
        } ?: return
        // SY <--

        viewModelScope.launchNonCancellable {
            downloadManager.enqueueChaptersToDelete(listOf(chapter.chapter.toDomainChapter()!!), manga)
        }
    }

    /**
     * Deletes all the pending chapters. This operation will run in a background thread and errors
     * are ignored.
     */
    private fun deletePendingChapters() {
        viewModelScope.launchNonCancellable {
            downloadManager.deletePendingChapters()
            tempFileManager.deleteTempFiles()
        }
    }

    // ==================== OCR Methods ====================

    /**
     * Get OCR blocks for a given page via Lens OCR API.
     *
     * Calls LensClient (already registered in AppModule) to run OCR on the page image,
     * then converts the result from OcrResult format (normalized 0..1 coords, single text string)
     * to OcrTextBlock format (normalized coords, lines list, orientation flag).
     *
     * Blocks on network I/O — call via withContext(Dispatchers.IO).
     * Errors are logged and handled gracefully (returns empty list).
     *
     * @param page The page to get OCR blocks for
     * @return List of OcrTextBlock with normalized coordinates (0.0–1.0), or empty list on error
     */
    suspend fun getOcrBlocks(page: ReaderPage): List<eu.kanade.tachiyomi.ui.reader.viewer.OcrTextBlock> {
        val chapterId = page.chapter.chapter.id ?: return emptyList()
        val ocrSource = state.value.ocrSource
        val cacheKey = OcrCacheKey(
            chapterId = chapterId,
            pageIndex = page.index,
            ocrSource = ocrSource,
        )

        ocrCache.get(cacheKey)?.let { return it }

        if (ocrSource.usesPersistentCache) {
            loadCachedOcrBlocks(page, ocrSource)?.let { cached ->
                return cached
            }
        }

        return ocrCache.load(cacheKey) {
            viewModelScope.async(ocrDispatcher) {
                withTimeoutOrNull(10_000) {
                    page.statusFlow.first { it == Page.State.Ready }
                } ?: run {
                    logcat(LogPriority.WARN) { "OCR skipped for page ${page.index}: not Ready within 10s" }
                    return@async emptyList()
                }

                fetchOcrBlocks(page, ocrSource)
            }
        }
    }

    suspend fun getCachedOcrBlocks(page: ReaderPage): List<eu.kanade.tachiyomi.ui.reader.viewer.OcrTextBlock> {
        val chapterId = page.chapter.chapter.id ?: return emptyList()
        val ocrSource = state.value.ocrSource
        val cacheKey = OcrCacheKey(chapterId = chapterId, pageIndex = page.index, ocrSource = ocrSource)

        ocrCache.get(cacheKey)?.let { return it }

        return if (ocrSource.usesPersistentCache) {
            loadCachedOcrBlocks(page, ocrSource).orEmpty()
        } else {
            emptyList()
        }
    }

    private suspend fun loadCachedOcrBlocks(
        page: ReaderPage,
        ocrSource: ReaderOcrSource,
    ): List<eu.kanade.tachiyomi.ui.reader.viewer.OcrTextBlock>? {
        val domainChapter = page.chapter.chapter.toDomainChapter() ?: return null
        val chapterId = domainChapter.id ?: return null
        val manga = state.value.manga ?: return null
        val mangaSource = sourceManager.getOrStub(manga.source)
        val cacheKey = OcrCacheKey(chapterId = chapterId, pageIndex = page.index, ocrSource = ocrSource)

        val diskBlocks = ocrFiles.loadPage(manga, domainChapter, mangaSource, page.index)
            ?: return null

        ocrCache.put(cacheKey, diskBlocks)
        logcat { "OCR disk hit: chapter=$chapterId page=${page.index} blocks=${diskBlocks.size}" }
        return diskBlocks
    }

    private fun scanOcrPages(currentPage: ReaderPage) {
        if (!isOcrEnabled()) return
        ocrScanJob?.cancel()
        ocrScanJob = viewModelScope.launch {
            val pages = currentPage.chapter.pages ?: return@launch
            val ahead = if (ocrMustRest()) 0 else OCR_LOOKAHEAD
            val window = pages.drop(currentPage.index).take(1 + ahead)
            wantHayai(window)
            val scanPages = window.filter { getCachedOcrBlocks(it).isEmpty() }
            if (scanPages.isEmpty()) return@launch

            var completed = 0
            mutableState.update {
                it.copy(
                    ocrScanProgress = OcrScanProgress(
                        completedPages = completed,
                        totalPages = scanPages.size,
                        activeWorkers = 0,
                    ),
                )
            }

            supervisorScope {
                scanPages.chunked(OCR_SCAN_WORKERS).forEach { batch ->
                    mutableState.update {
                        it.copy(
                            ocrScanProgress = it.ocrScanProgress?.copy(activeWorkers = batch.size),
                        )
                    }

                    batch.map { page ->
                        async { getOcrBlocks(page) }
                    }.awaitAll()

                    completed += batch.size
                    mutableState.update {
                        it.copy(
                            ocrScanProgress = it.ocrScanProgress?.copy(
                                completedPages = completed.coerceAtMost(scanPages.size),
                                activeWorkers = 0,
                            ),
                        )
                    }
                }
            }
            delay(800)
            mutableState.update { it.copy(ocrScanProgress = null) }
        }
    }

    private fun wantHayai(pages: List<ReaderPage>) {
        if (!readerPreferences.hayaiText().get()) return
        hayaiWanted = pages
        if (hayaiJob?.isActive == true) return
        hayaiJob = viewModelScope.launch(hayaiDispatcher) {
            val later = HashSet<Pair<Long, Int>>()
            while (readerPreferences.hayaiText().get() && isOcrEnabled()) {
                val page = hayaiWanted.firstOrNull { p -> p.chapter.chapter.id?.let { (it to p.index) !in hayaiTried && (it to p.index) !in later } == true } ?: break
                val key = page.chapter.chapter.id!! to page.index
                val outcome = try {
                    hayaiPage(page)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.WARN, e) { "Hayai: page ${page.index} failed" }
                    HayaiOutcome.LATER
                }
                when (outcome) {
                    HayaiOutcome.DONE -> hayaiTried += key
                    HayaiOutcome.LATER -> later += key
                    HayaiOutcome.NO_READER -> break
                }
            }
        }
    }

    private enum class HayaiOutcome { DONE, LATER, NO_READER }

    private fun readTextAgain() {
        val pages = textShown
        if (pages.isEmpty() || !isOcrEnabled() || !hayaiText.readingAgain.compareAndSet(false, true)) return
        viewModelScope.launch(ocrDispatcher) {
            try {
                pages.forEach { readTextAgain(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "OCR: reading the page again failed" }
            } finally {
                hayaiText.readingAgain.value = false
            }
        }
    }

    private suspend fun readTextAgain(page: ReaderPage) {
        val key = (page.chapter.chapter.id ?: return) to page.index
        val lens = fetchOcrBlocks(page, state.value.ocrSource, fresh = true)
        if (lens.isEmpty()) return
        hayaiTried -= key
        hayaiWhere.remove(key)
        val hayai = if (readerPreferences.hayaiText().get()) hayaiPage(page, logText = true) else HayaiOutcome.NO_READER
        logcat.logcat("KumahonOcr", LogPriority.INFO) { "OCR: page ${page.index} read again (${lens.size} boxes, Hayai $hayai)" }
        if (hayai == HayaiOutcome.DONE) hayaiTried += key
        mutableOcrUpdates.emit(key)
        showHayaiState()
    }

    private fun showHayaiState() {
        hayaiText.page.value = hayaiShown?.let { hayaiWhere[it] } ?: eu.kanade.tachiyomi.data.ocr.HayaiText.PageState.WAITING
    }

    private fun hayaiRead(key: Pair<Long, Int>, state: eu.kanade.tachiyomi.data.ocr.HayaiText.PageState) {
        hayaiWhere[key] = state
        showHayaiState()
    }

    private suspend fun hayaiPage(page: ReaderPage, logText: Boolean = false): HayaiOutcome {
        val domainChapter = page.chapter.chapter.toDomainChapter() ?: return HayaiOutcome.DONE
        val chapterId = domainChapter.id ?: return HayaiOutcome.DONE
        val manga = state.value.manga ?: return HayaiOutcome.LATER
        val source = sourceManager.getOrStub(manga.source)
        val ocrSource = state.value.ocrSource
        if (ocrSource.usesPersistentCache && ocrFiles.loadPageData(manga, domainChapter, source, page.index)?.engine == chimahon.ocr.HAYAI_ENGINE) {
            if (!hayaiWhere.containsKey(chapterId to page.index)) hayaiRead(chapterId to page.index, eu.kanade.tachiyomi.data.ocr.HayaiText.PageState.DONE)
            return HayaiOutcome.DONE
        }
        val here = !ocrMustRest()
        if (!hayaiText.canRead(here)) return HayaiOutcome.NO_READER
        val lens = getOcrBlocks(page)
        if (lens.isEmpty()) return HayaiOutcome.LATER
        if (lens.any { it.language.isNotEmpty() && !it.language.startsWith("ja") }) return HayaiOutcome.DONE
        val bytes = withIOContext { page.stream?.invoke()?.use { it.readBytes() } } ?: return HayaiOutcome.LATER
        val start = SystemClock.elapsedRealtime()
        val (where, texts) = hayaiText.read(bytes, chimahon.ocr.hayaiUnits(lens), here) ?: return HayaiOutcome.NO_READER
        val blocks = chimahon.ocr.withHayaiTexts(lens, texts)
        if (logText) {
            fun at(vararg v: Float) = v.joinToString(",") { "%.3f".format(java.util.Locale.ROOT, it) }
            lens.forEachIndexed { i, box ->
                logcat.logcat("KumahonOcr", LogPriority.INFO) {
                    val lines = box.lines.mapIndexed { j, line -> box.lineGeometries?.getOrNull(j)?.let { "$line@${at(it.xmin, it.ymin, it.xmax, it.ymax)}" } ?: line }
                    "OCR again: page ${page.index} box $i [${at(box.xmin, box.ymin, box.xmax, box.ymax)}] vertical=${box.vertical} lens=$lines lines=${blocks[i].lines}"
                }
            }
        }
        if (ocrSource.usesPersistentCache) {
            ocrFiles.savePage(manga, domainChapter, source, page.index, blocks, lens.firstOrNull()?.language?.ifEmpty { null } ?: chimahon.ocr.OcrLanguage.JAPANESE.bcp47, chimahon.ocr.HAYAI_ENGINE)
        }
        ocrCache.put(OcrCacheKey(chapterId, page.index, ocrSource), blocks)
        logcat.logcat("KumahonOcr", LogPriority.INFO) { "Hayai: page ${page.index} read on the $where in ${SystemClock.elapsedRealtime() - start} ms (${blocks.size} boxes)" }
        hayaiRead(chapterId to page.index, if (where == "pc") eu.kanade.tachiyomi.data.ocr.HayaiText.PageState.PC else eu.kanade.tachiyomi.data.ocr.HayaiText.PageState.TABLET)
        mutableOcrUpdates.emit(chapterId to page.index)
        return HayaiOutcome.DONE
    }

    private fun ocrMustRest(): Boolean {
        val power = application.getSystemService(android.os.PowerManager::class.java) ?: return false
        return power.isPowerSaveMode ||
            (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q && power.currentThermalStatus >= android.os.PowerManager.THERMAL_STATUS_MODERATE)
    }

    private fun cancelOcrScan() {
        ocrScanJob?.cancel()
        ocrScanJob = null
        mutableState.update { it.copy(ocrScanProgress = null) }
    }

    private fun getSelectedReaderPage(): ReaderPage? {
        val currentChapter = state.value.currentChapter ?: return null
        val pages = currentChapter.pages ?: return null
        val pageIndex = (state.value.currentPage - 1).coerceAtLeast(0)
        return pages.getOrNull(pageIndex)
    }

    private data class ChapterFileInfo(
        val chapterFile: com.hippo.unifile.UniFile,
        val baseDir: com.hippo.unifile.UniFile,
        val chapterName: String,
    )

    private suspend fun fetchOcrBlocks(
        page: ReaderPage,
        ocrSource: ReaderOcrSource,
        fresh: Boolean = false,
    ): List<eu.kanade.tachiyomi.ui.reader.viewer.OcrTextBlock> {
        if (!isOcrEnabled()) return emptyList()
        val startMs = SystemClock.elapsedRealtime()
        val dbChapter = page.chapter.chapter
        val domainChapter = dbChapter.toDomainChapter() ?: return emptyList()
        val chapterId = domainChapter.id ?: return emptyList()
        val cacheKey = OcrCacheKey(chapterId = chapterId, pageIndex = page.index, ocrSource = ocrSource)

        val manga = state.value.manga ?: return emptyList()
        val source = sourceManager.getOrStub(manga.source)

        val ocrLang = run {
            val profile = dictionaryPreferences.profileResolver.resolve(
                mangaId = manga.id,
                sourceId = manga.source,
                sourceLang = source.lang,
            )
            chimahon.ocr.OcrLanguage.entries.find {
                it.bcp47.equals(profile.languageCode, ignoreCase = true)
            } ?: chimahon.ocr.OcrLanguage.JAPANESE
        }

        if (ocrDiagLoggedChapters.add(chapterId)) {
            logcat.logcat("KumahonOcr", LogPriority.INFO) {
                "OCR setup: chapter=$chapterId ocrSource=$ocrSource engine=${dictionaryPreferences.ocrEngine().get()} " +
                    "lang=${ocrLang.bcp47} modelsDownloaded=${Injekt.get<eu.kanade.tachiyomi.data.ocr.ModelDownloader>().isDownloaded} " +
                    "localAvailable=${Injekt.get<eu.kanade.tachiyomi.data.ocr.LocalOcrBridge>().isAvailable} " +
                    "overlay=${readerPreferences.ocrOverlayEnabled().get()} " +
                    "twoFinger=${readerPreferences.ocrTwoFingerGestureEnabled().get()}"
            }
        }

        if (ocrSource.usesPersistentCache && !fresh) {
            val diskBlocks = ocrFiles.loadPage(manga, domainChapter, source, page.index)
            if (diskBlocks != null) {
                ocrCache.put(cacheKey, diskBlocks)
                logcat { "OCR disk hit: chapter=$chapterId page=${page.index} blocks=${diskBlocks.size}" }
                return diskBlocks
            }
        }

        return try {
            val imageBytes = withIOContext {
                page.stream?.invoke()?.use { it.readBytes() }
            } ?: run {
                logcat { "OCR: No stream for page ${page.index}" }
                return emptyList()
            }

            val blocks = pageRecognizer(ocrSource.recognitionEngine).pageBlocks(imageBytes, ocrLang, ocrLang.bcp47)

            savePersistentOcrBlocks(
                ocrSource = ocrSource,
                manga = manga,
                chapter = domainChapter,
                source = source,
                pageIndex = page.index,
                blocks = blocks,
                language = ocrLang.bcp47,
            )

            ocrCache.put(cacheKey, blocks)

            val elapsedMs = SystemClock.elapsedRealtime() - startMs
            if (elapsedMs >= 1200) {
                logcat(LogPriority.WARN) {
                    "OCR slow path: chapter=${page.chapter.chapter.id} page=${page.index} blocks=${blocks.size} time=${elapsedMs}ms"
                }
            } else {
                logcat {
                    "OCR success: chapter=${page.chapter.chapter.id} page=${page.index} blocks=${blocks.size} time=${elapsedMs}ms"
                }
            }
            blocks
        } catch (e: Exception) {
            val elapsedMs = SystemClock.elapsedRealtime() - startMs
            logcat(LogPriority.WARN, e) {
                "OCR pipeline failed: chapter=${page.chapter.chapter.id} page=${page.index} after=${elapsedMs}ms"
            }
            emptyList()
        }
    }

    private suspend fun savePersistentOcrBlocks(
        ocrSource: ReaderOcrSource,
        manga: Manga,
        chapter: Chapter,
        source: Source,
        pageIndex: Int,
        blocks: List<chimahon.ocr.OcrTextBlock>,
        language: String,
    ) {
        if (!ocrSource.usesPersistentCache) return
        ocrFiles.savePage(manga, chapter, source, pageIndex, blocks, language)
    }

    @Immutable
    data class OcrScanProgress(
        val completedPages: Int,
        val totalPages: Int,
        val activeWorkers: Int,
    )

    @Immutable
    data class State(
        val manga: Manga? = null,
        val viewerChapters: ViewerChapters? = null,
        val bookmarked: Boolean = false,
        val isLoadingAdjacentChapter: Boolean = false,
        val currentPage: Int = -1,

        /**
         * Viewer used to display the pages (pager, webtoon, ...).
         */
        val viewer: Viewer? = null,
        val dialog: Dialog? = null,
        val menuVisible: Boolean = false,
        @field:IntRange(from = -100, to = 100) val brightnessOverlayValue: Int = 0,
        val ocrScanProgress: OcrScanProgress? = null,
        val makingPages: Int = 0,
        val ocrSource: ReaderOcrSource = ReaderOcrSource.AUTOMATIC,

        // SY -->
        /** for display page number in double-page mode */
        val currentPageText: String = "",
        /** the chapter of the page [currentPageText] is about (set with it, so a bookmark never lands in the neighbouring volume) */
        val currentPageChapterId: Long = -1L,
        val paceKey: Long? = null,
        val prompt: Boolean = false,
        val paceStop: Boolean = false,
        val pausing: Boolean = false,
        val meta: RaisedSearchMetadata? = null,
        val mergedManga: Map<Long, Manga>? = null,
        val ehUtilsVisible: Boolean = false,
        val lastShiftDoubleState: Boolean? = null,
        val indexPageToShift: Int? = null,
        val indexChapterToShift: Long? = null,
        val doublePages: Boolean = false,
        val dateRelativeTime: Boolean = true,
        val autoScroll: Boolean = false,
        val isAutoScrollEnabled: Boolean = false,
        val ehAutoscrollFreq: String = "",
        // SY <--
    ) {
        val currentChapter: ReaderChapter?
            get() = viewerChapters?.currChapter

        val totalPages: Int
            get() = currentChapter?.pages?.size ?: -1
    }

    sealed interface Dialog {
        data object Loading : Dialog
        data object Settings : Dialog
        data object ReadingModeSelect : Dialog
        data object OrientationModeSelect : Dialog

        /** Glass: the OCR side panel ("Auto ▾" in the top bar). */
        data object OcrSource : Dialog

        // SY -->
        data object ChapterList : Dialog
        // SY <--

        data class PageActions(
            val page: ReaderPage,
            // SY -->
            val extraPage: ReaderPage? = null,
            // SY <--
            /** Glass: the text of the OCR bubble the long-press hit, else null. */
            val bubbleText: String? = null,
        ) : Dialog {
            /** The two pages in reading order (the pressed one may be [page] even when it is the second). */
            fun inSpreadOrder(): Pair<ReaderPage, ReaderPage?> =
                if (extraPage != null && extraPage.index < page.index) extraPage to page else page to extraPage
        }

        // SY -->
        data object AutoScrollHelp : Dialog
        data object RetryAllHelp : Dialog
        data object BoostPageHelp : Dialog
        // SY <--
    }

    sealed interface Event {
        data object ReloadViewerChapters : Event
        data object PageChanged : Event
        data object InitializeOcrResources : Event
        data class SetOrientation(val orientation: Int) : Event
        data class FromPc(val page: Int) : Event
        data class SetCoverResult(val result: SetAsCoverResult) : Event

        data class SavedImage(val result: SaveImageResult) : Event
        data class ShareImage(
            val uri: Uri,
            val page: ReaderPage,
            // SY -->
            val secondPage: ReaderPage? = null,
            // SY <--
            val size: String? = null,
        ) : Event
        data class CopyImage(val uri: Uri, val size: String?) : Event
    }

    private fun trackMangaStats(newPage: ReaderPage?) {
        if (newPage == null) consumedMangaStatsPages.clear()

        val now = SystemClock.elapsedRealtime()
        val prevPage = currentMangaStatsPage
        val rawTime = now - lastMangaStatsTime
        val timeSpent = min(rawTime, 120_000L)

        if (prevPage != null && !incognitoMode && timeSpent > 500 && prevPage.index !in consumedMangaStatsPages) {
            consumedMangaStatsPages.add(prevPage.index)
            viewModelScope.launchIO {
                val blocks = getCachedOcrBlocks(prevPage)
                val chars = if (blocks.isNotEmpty()) {
                    blocks.sumOf { block -> block.fullText.length }
                } else {
                    0
                }
                com.canopus.chimareader.data.MangaStatsStorage.addStats(application, chars, timeSpent, manga?.id ?: 0)
                if (mangaStatsTracking) {
                    // on the main thread: page turns run in parallel here and would lose a page's numbers
                    withUIContext {
                        mangaStatsSessionCharacters += chars
                        mangaStatsSessionTimeMs += timeSpent
                    }
                }
                if (showMangaStats) {
                    refreshMangaStatsEstimate()
                }
            }
        }

        currentMangaStatsPage = newPage
        lastMangaStatsTime = now
        if (showMangaStats) {
            refreshMangaStatsEstimate()
        }
    }

    private fun refreshMangaStatsEstimate() {
        viewModelScope.launchIO {
            val estimate = buildMangaStatsEstimate()
            withUIContext {
                mangaStatsEstimate = estimate
            }
        }
    }

    private suspend fun buildMangaStatsEstimate(): MangaStatsEstimate {
        val viewerChapters = state.value.viewerChapters ?: return MangaStatsEstimate()
        val currentChapter = viewerChapters.currChapter
        val currentPages = currentChapter.pages.orEmpty()
        if (currentPages.isEmpty()) return MangaStatsEstimate()

        val currentPageIndex = (
            state.value.currentPage
                .takeIf { it > 0 }
                ?.minus(1)
                ?: currentMangaStatsPage?.index
                ?: 0
            ).coerceIn(currentPages.indices)

        val averageCharsPerPage = averageMangaCharsPerPage(currentPages)
        val remainingChapterCharacters = estimateMangaPageCharacters(
            pages = currentPages,
            startIndex = currentPageIndex,
            fallbackCharsPerPage = averageCharsPerPage,
        )

        var estimateList: List<ReaderChapter> = chapterList
        var currentChapterIndex = estimateList.indexOf(currentChapter)
        if (currentChapterIndex < 0) {
            // opened from the Glass volume list, not in the reader's list: count the volumes after it in the full list
            val all = fullChapterList()
            estimateList = all.map(::resolveChapter)
            currentChapterIndex = all.indexOfFirst { it.id == currentChapter.chapter.id }
        }
        val loadedPageCounts = estimateList.mapNotNull { it.pages?.size }.filter { it > 0 }
        val fallbackPagesPerChapter = when {
            loadedPageCounts.isNotEmpty() -> loadedPageCounts.average()
            currentPages.isNotEmpty() -> currentPages.size.toDouble()
            else -> 0.0
        }
        val remainingFuturePages = if (currentChapterIndex >= 0) {
            estimateList
                .drop(currentChapterIndex + 1)
                .sumOf { chapter ->
                    chapter.pages?.size?.takeIf { it > 0 }?.toDouble() ?: fallbackPagesPerChapter
                }
        } else {
            0.0
        }
        val remainingBookCharacters = remainingChapterCharacters +
            (remainingFuturePages * averageCharsPerPage).toInt()

        // Page-based estimation calculation
        val remainingChapterPages = (currentPages.size - currentPageIndex).coerceAtLeast(0)
        val remainingBookPages = remainingChapterPages + remainingFuturePages

        val sessionPagesRead = consumedMangaStatsPages.size
        val avgTimePerPageMs = if (sessionPagesRead > 0 && mangaStatsSessionTimeMs > 0) {
            val calculatedAvg = mangaStatsSessionTimeMs.toDouble() / sessionPagesRead.toDouble()
            calculatedAvg.coerceIn(5000.0, 120000.0) // Clamp between 5s and 120s
        } else {
            20000.0 // Default fallback of 20 seconds per page
        }

        val remainingChapterSeconds = (remainingChapterPages * avgTimePerPageMs) / 1000.0
        val remainingBookSeconds = (remainingBookPages * avgTimePerPageMs) / 1000.0

        return MangaStatsEstimate(
            remainingBookCharacters = remainingBookCharacters,
            remainingChapterCharacters = remainingChapterCharacters,
            remainingBookSeconds = remainingBookSeconds,
            remainingChapterSeconds = remainingChapterSeconds,
        )
    }

    private suspend fun averageMangaCharsPerPage(currentPages: List<ReaderPage>): Double {
        val consumedPageCount = consumedMangaStatsPages.size
        if (mangaStatsSessionCharacters > 0 && consumedPageCount > 0) {
            return mangaStatsSessionCharacters.toDouble() / consumedPageCount.toDouble()
        }

        val knownPageCharacters = currentPages.mapNotNull { page ->
            getCachedOcrBlocks(page)
                .sumOf { block -> block.fullText.length }
                .takeIf { it > 0 }
        }
        val avg = knownPageCharacters.takeIf { it.isNotEmpty() }?.average() ?: 0.0
        return if (avg > 0.0) avg else 100.0
    }

    private suspend fun estimateMangaPageCharacters(
        pages: List<ReaderPage>,
        startIndex: Int,
        fallbackCharsPerPage: Double,
    ): Int {
        if (pages.isEmpty() || startIndex !in pages.indices) return 0
        return pages.drop(startIndex).sumOf { page ->
            val knownChars = getCachedOcrBlocks(page).sumOf { block -> block.fullText.length }
            if (knownChars > 0) knownChars else fallbackCharsPerPage.toInt()
        }
    }
}

private const val OCR_SCAN_WORKERS = 2
private const val OCR_LOOKAHEAD = 2
