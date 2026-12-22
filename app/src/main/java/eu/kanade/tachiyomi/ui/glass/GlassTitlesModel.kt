package eu.kanade.tachiyomi.ui.glass

import chimahon.anilist.AniListLibraryEntry
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.tachiyomi.data.anilist.AniListLibrary
import eu.kanade.tachiyomi.data.anilist.VolumeCounts
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.ui.glass.title.GlassTitleState
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository
import tachiyomi.source.local.LocalSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Shared by the glass Home and Library pages; lives as long as [GlassHomeScreen], so Library filters survive tab changes. */
class GlassTitlesModel(
    private val aniList: AniListLibrary = Injekt.get(),
    private val trackRepository: TrackRepository = Injekt.get(),
    private val getLibraryManga: GetLibraryManga = Injekt.get(),
    private val getChaptersByMangaId: GetChaptersByMangaId = Injekt.get(),
    private val volumeCounts: VolumeCounts = Injekt.get(),
    private val sourceCoverage: eu.kanade.tachiyomi.data.coverage.SourceCoverage = Injekt.get(),
) : ScreenModel {

    // first load only: where Home's ~0.8 s goes (KumahonTiming "Home load: <step>")
    private val t0 = android.os.SystemClock.elapsedRealtime()
    @Volatile private var firstLoad = true
    private fun step(what: String) { if (firstLoad) eu.kanade.tachiyomi.util.KumahonTiming.since("Home load: $what", t0) }

    /** null until the first load. */
    val titles: StateFlow<List<GlassTitle>?> = combine(
        combine(
            flow { emitAll(aniList.entries) }.onEach { step("AniList list read") }, // first access reads the cache file: keep it off the main thread
            trackRepository.getTracksAsFlow().onEach { step("tracks read") },
            getLibraryManga.subscribe().onEach { step("library read") },
            flow { eu.kanade.tachiyomi.data.pace.Pace.loaded.await(); emitAll(eu.kanade.tachiyomi.data.sync.HomeShare.held) },
            eu.kanade.tachiyomi.data.pace.Pace.reading.titles,
        ) { entries, tracks, library, held, _ -> step("AniList list + tracks + library read"); load(entries, tracks, library, held).also { step("titles built"); firstLoad = false } },
        // the background filler learns a count every ~2 s: recompute the grid at most once a second
        flow { emitAll(volumeCounts.counts) }.conflate().transform { emit(it); delay(1_000) },
        // what the cached source coverage has, read once per Home load (files: off the main thread, as the flow is)
        flow { volumeCounts.resetOnce(); emit(eu.kanade.tachiyomi.data.sync.HomeShare.maxVolumes(sourceCoverage.freshMaxVolumes())) }, // once, before the first grid (the shelf must not reorder under the reader's eyes)
    ) { list, counts, cached -> eu.kanade.tachiyomi.data.sync.HomeShare.withElsewhere(GlassTitles.withCounts(list, counts, cached)) }
        .flowOn(Dispatchers.IO)
        // stops 5 s after the UI stops collecting (reader open), so page turns don't re-run this
        .stateIn(screenModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        eu.kanade.tachiyomi.util.KumahonTiming.since("app start: Home model made", android.os.Process.getStartElapsedRealtime())
        // volume counts AniList doesn't give (releasing titles), from MangaDex; once per app run, ends with this model
        screenModelScope.launch(Dispatchers.IO) {
            volumeCounts.fill(GlassTitles.fillOrder(titles.filterNotNull().first()))
        }
        screenModelScope.launch(Dispatchers.IO) { eu.kanade.tachiyomi.ui.glass.title.ChapterNews.check() }
    }

    val error: StateFlow<String?> get() = aniList.error

    var refreshing by mutableStateOf(false)
        private set

    fun refreshIfStale() {
        screenModelScope.launch(Dispatchers.IO) { if (!refreshing && System.currentTimeMillis() - aniList.refreshedAt.value > STALE_MS) aniList.refresh() }
    }

    fun refresh() {
        if (refreshing) return
        refreshing = true
        screenModelScope.launch {
            aniList.refresh()
            refreshing = false
        }
    }

    // Library page state
    var query by mutableStateOf("")
    var filters by mutableStateOf(TitleFilters())
    var sort by mutableStateOf(GlassSort.LAST_READ)

    /** The Library grid and its chip counts, off the main thread; null until the first load. */
    val library: StateFlow<LibraryView?> = combine(
        titles.filterNotNull(),
        snapshotFlow { Triple(query, filters, sort) },
    ) { all, (q, f, s) -> GlassTitles.view(all, q, f, s) }
        .flowOn(Dispatchers.Default)
        .stateIn(screenModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private suspend fun load(
        entries: List<AniListLibraryEntry>,
        tracks: List<Track>,
        library: List<LibraryManga>,
        held: Set<Long>,
    ): List<GlassTitle> {
        val local = library.filter { it.manga.source == LocalSource.ID }.associateBy { it.id }
        val linked = tracks
            .filter { it.trackerId == TrackerManager.ANILIST }
            .mapNotNull { t -> local[t.mangaId]?.let { t.remoteId to it } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, ms) ->
                ms.maxBy { it.totalChapters }.let {
                    // every chapter's number (one query per linked series, ~15): volumes here count only 1..total
                    val chapters = getChaptersByMangaId.await(it.id)
                    val numbers = chapters.map { c -> c.chapterNumber }
                    GlassTitles.Local(it.id, it.totalChapters.toInt(), it.readCount.toInt(), it.lastRead, numbers, chapters.map { c -> c.read })
                }
            }
        step("volumes of ${linked.size} linked titles read")
        val elsewhere = chimahon.srs.Cards.received(Injekt.get<android.app.Application>())
        val chapterRead = eu.kanade.tachiyomi.ui.glass.title.chaptersLastRead()
        val chapterOpen = eu.kanade.tachiyomi.ui.glass.title.chaptersOpen()
        val reading = eu.kanade.tachiyomi.data.pace.Pace.reading
        val list = GlassTitles.build(entries, linked).map { t ->
            val at = elsewhere.readAt(kumahub.srs.SyncProtocol.itemKey(t.mediaId, t.name))?.takeIf { it > 0 }
            val streamed = chapterRead[t.mediaId]?.takeIf { it > (t.lastRead ?: 0L) }
            if (t.mediaId in chapterRead && reading.title(t.mediaId).chapters == null) reading.mode(t.mediaId, streamed != null, seed = true)
            (if (at == null) t else t.copy(readElsewhere = at)).let { if (streamed == null) it else it.copy(lastRead = streamed) }
                .let {
                    if (reading.title(t.mediaId).chapters == true) {
                        it.copy(chapterMode = true, chaptersOpen = t.mediaId in chapterOpen, chapter = eu.kanade.tachiyomi.ui.glass.title.chapterResume(t.mediaId, t.localMangaId))
                    } else {
                        it
                    }
                }
        }

        val next = mutableMapOf<Long, NextVolume>()
        val markedUnread = Injekt.get<tachiyomi.core.common.preference.PreferenceStore>()
            .getStringSet("glass_marked_unread", emptySet()).get().mapNotNullTo(mutableSetOf()) { it.toLongOrNull() }
        val candidates = GlassTitles.heroCandidates(list.filter { reading.title(it.mediaId).chapters != true }, held) { t ->
            t.localMangaId?.let { local[it] }?.let { it.readCount < it.totalChapters } == true
        }
        // five at a time side by side (a query + a folder listing each, ~40 ms): 200 ms one after another at start
        for (chunk in candidates.chunked(5)) {
            val found = kotlinx.coroutines.coroutineScope {
                chunk.map { c ->
                    async {
                        val manga = local.getValue(c.localMangaId!!).manga
                        val chapters = getChaptersByMangaId.await(manga.id, applyFilter = true)
                        GlassTitleState.nextUnread(
                            chapters,
                            GlassTitleState.emptyUrls(chapters),
                            c.total ?: 0, // AniList's volume count; totalChapters is the number of files
                            c.entry.progressVolumes,
                            markedUnread,
                        )?.let { c.mediaId to NextVolume(it.id, it.name, it.chapterNumber, it.lastPageRead) }
                    }
                }.awaitAll()
            }
            for (f in found.filterNotNull()) if (next.size < 5) next[f.first] = f.second
            if (next.size == 5) break
        }
        return if (next.isEmpty()) list else list.map { t -> next[t.mediaId]?.let { t.copy(next = it) } ?: t }
    }
    companion object {
        private const val STALE_MS = 15 * 60 * 1000L
    }
}
