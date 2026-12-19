package eu.kanade.tachiyomi.ui.glass.title

import chimahon.anilist.AniListClient
import chimahon.anilist.AniListLibraryEntry
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.chapter.interactor.SetReadStatus
import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.domain.track.model.toDomainTrack
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.data.anilist.AniListLibrary
import eu.kanade.tachiyomi.data.coverage.Coverage
import eu.kanade.tachiyomi.data.coverage.SourceCoverage
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.download.LocalSeriesSync
import eu.kanade.tachiyomi.data.sync.HubPlaces
import eu.kanade.tachiyomi.util.KumahonTiming
import eu.kanade.tachiyomi.data.download.RealDebridQueue
import eu.kanade.tachiyomi.data.mangadex.VolumeCovers
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.anilist.Anilist
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import android.app.Application
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.domain.track.interactor.TrackChapter
import exh.util.nullIfEmpty
import exh.util.trimOrNull
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import tachiyomi.core.common.preference.CheckboxState
import tachiyomi.core.common.preference.mapAsCheckboxState
import tachiyomi.core.common.util.lang.launchNonCancellable
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.chapter.interactor.UpdateChapter
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.domain.track.repository.TrackRepository
import tachiyomi.source.local.LocalSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import com.hippo.unifile.UniFile
import kotlinx.coroutines.withContext
import tachiyomi.source.local.io.LocalSourceFileSystem
import java.io.File
import tachiyomi.domain.track.model.Track as DomainTrack

/**
 * The glass title page of one AniList media: the cached list entry (works offline and with nothing local), the
 * local-source series bound to it by an AniList track row, MangaDex volume covers, each Real-Debrid source's coverage
 * and the queue rows of this title.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GlassTitleScreenModel(
    val mediaId: Long,
    private val library: AniListLibrary = Injekt.get(),
    private val coverageService: SourceCoverage = Injekt.get(),
    private val queue: RealDebridQueue = Injekt.get(),
    private val volumeCovers: VolumeCovers = Injekt.get(),
    private val trackRepository: TrackRepository = Injekt.get(),
    private val chapterRepository: ChapterRepository = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val getFavorites: GetFavorites = Injekt.get(),
    private val setReadStatus: SetReadStatus = Injekt.get(),
    private val insertTrack: InsertTrack = Injekt.get(),
    private val trackChapter: TrackChapter = Injekt.get(),
    private val updateChapter: UpdateChapter = Injekt.get(),
    private val getCategories: GetCategories = Injekt.get(),
    private val setMangaCategories: SetMangaCategories = Injekt.get(),
    private val updateManga: UpdateManga = Injekt.get(),
    private val trackerManager: TrackerManager = Injekt.get(),
    private val trackPreferences: TrackPreferences = Injekt.get(),
    val downloadPreferences: DownloadPreferences = Injekt.get(),
) : ScreenModel {

    /** Chapter ids marked unread by hand: AniList's count no longer shows their file as read ([GlassTitleState.cells]). */
    val markedUnread = Injekt.get<tachiyomi.core.common.preference.PreferenceStore>().getStringSet("glass_marked_unread", emptySet())

    /** The local-source series of this title, its AniList track row (null: matched by name, logged out) and its volumes. */
    data class Local(val manga: Manga, val track: DomainTrack?, val chapters: List<Chapter>, val volumes: List<LocalVolume>)

    /** An edit shown before AniList answers; dropped on failure (the control reverts). */
    private val pending = MutableStateFlow<AniListLibraryEntry?>(null)

    /** The list entry, else what Discover left in [AniListLibrary.remember] (status ""); null when neither knows it. */
    val entry: StateFlow<AniListLibraryEntry?> = combine(
        flow { emitAll(library.entries) }, // first access reads the cache file: off the main thread
        pending,
    ) { entries, p -> p ?: entries.firstOrNull { it.mediaId == mediaId } ?: library.get(mediaId) }
        .flowOn(Dispatchers.IO)
        // the first frame already has it (Home / Discover loaded the list): no "not on your list" frame, no layout jump
        // ponytail: reads the list file on the main thread if nothing touched it yet (~300 KB); never seen from the UI
        .stateIn(screenModelScope, SharingStarted.Eagerly, library.get(mediaId))

    /** On Pedro's AniList list (the cache), not only visited from Discover. */
    val onList: Boolean get() = library.entries.value.any { it.mediaId == mediaId }

    /** The fallback link ([resolveLocal]) is written once per open. */
    private var linkTried = false

    /** Chapter url -> its dateUpload when its file was deleted here: the row stays (read state), the volume does not. */
    private val deletedUrls = MutableStateFlow(emptyMap<String, Long>())

    private val openedAt = android.os.SystemClock.elapsedRealtime()

    private val localFlow = combine(
        trackRepository.getTracksAsFlow()
            .map { tracks -> tracks.filter { it.trackerId == TrackerManager.ANILIST } }
            .distinctUntilChanged(),
        entry.distinctUntilChangedBy { it?.titles },
    ) { tracks, e -> tracks to e }
        .map { (tracks, e) -> resolveLocal(tracks, e) to (e != null) }
        .distinctUntilChanged()
        .flatMapLatest { (pair, entryKnown) ->
            if (pair == null) {
                // none before the entry is known may only mean "not matched by name yet"
                flowOf(LocalLoad(entryKnown, null))
            } else {
                // the files are only re-checked when the chapter list changes, not on every page turn
                var seenKey = emptyList<Pair<String, Long>>()
                var empty = emptySet<String>()
                combine(chapterRepository.getChapterByMangaIdAsFlow(pair.first.id), deletedUrls) { chapters, deleted -> chapters to deleted }.transform { (chapters, deleted) ->
                    val readAt = HubPlaces.readAt(pair.first.id)
                    fun hubPage(c: Chapter) = if (c.read) null else HubPlaces.find(pair.first.title, pair.second?.remoteId, c.chapterNumber.toFloat(), null, readAt[c.id] ?: 0L)?.page?.toLong()
                    fun load(): LocalLoad {
                        // deleted here and not replaced since (dateUpload unchanged); an emptied folder lists as "unreadable", so emptyUrls alone would miss them
                        val gone = chapters.filter { deleted[it.url] == it.dateUpload }.mapTo(mutableSetOf()) { it.url }
                        val volumes = chapters.filter { it.url !in empty && it.url !in gone }.mapNotNull { c ->
                            GlassTitleState.volumeNumber(c)?.let { LocalVolume(c.id, it, c.read, hubPage(c) ?: c.lastPageRead, c.bookmark) }
                        }
                        return LocalLoad(true, Local(pair.first, pair.second, chapters, GlassTitleState.dedupe(volumes)))
                    }
                    val key = chapters.map { it.url to it.dateUpload } // dateUpload = file lastModified: a replaced file changes it
                    if (key != seenKey) {
                        // first time: the database's list at once; the file check (one storage call per file) follows
                        if (seenKey.isEmpty()) emit(load()).also { KumahonTiming.since("title page local: database", openedAt) }
                        empty = GlassTitleState.emptyUrls(chapters)
                        seenKey = key
                        KumahonTiming.since("title page local: files checked", openedAt)
                    }
                    emit(load())
                }
            }
        }
        .filter { it.ready || !lastLocal.containsKey(mediaId) } // a reopen keeps the last files until the new ones are known
        .onEach { if (it.local != null) lastLocal[mediaId] = it.local }
        .flowOn(Dispatchers.IO)

    /**
     * [ready] false = the local files are not known yet (a null [local] then is "not loaded", not "none"). One value,
     * so the page never sees "ready" with the old files. Starts from this title's last open: a reopen is whole at once.
     */
    data class LocalLoad(val ready: Boolean, val local: Local?)

    val load: StateFlow<LocalLoad> = localFlow.stateIn(
        screenModelScope,
        SharingStarted.Eagerly,
        lastLocal[mediaId]?.let { LocalLoad(true, it) } ?: LocalLoad(false, null),
    )

    val local: StateFlow<Local?> = load.map { it.local }.stateIn(screenModelScope, SharingStarted.Eagerly, load.value.local)

    /** The last "Delete read" size of this title, shown until it is counted again. */
    var readBytes: Long
        get() = lastReadBytes[mediaId] ?: 0L
        set(v) { lastReadBytes[mediaId] = v }

    val rows: StateFlow<List<RealDebridQueue.Row>> = queue.rows
        .map { rows -> rows.filter { it.mediaId == mediaId } }
        .stateIn(screenModelScope, SharingStarted.Eagerly, emptyList())

    /** Enabled Real-Debrid sources in the preferred order. */
    private val _sources = MutableStateFlow(coverageService.sources()) // in memory: an empty first frame said "no source is on"
    val sources: StateFlow<List<HttpSource>> = _sources.asStateFlow()

    private val _coverage = MutableStateFlow<Map<Long, Coverage>>(emptyMap())
    val coverage: StateFlow<Map<Long, Coverage>> = _coverage.asStateFlow()

    /** The source card with the radio on; null = the default ([GlassTitleState.defaultSource]). */
    val chosen = MutableStateFlow<Long?>(null)

    private val _covers = MutableStateFlow<Map<Int, String>>(emptyMap())
    val covers: StateFlow<Map<Int, String>> = _covers.asStateFlow()

    /** Volume → its own first page ([LocalVolumeCovers]), filled in as each is ready; wins over [covers]. */
    private val _localCovers = MutableStateFlow(lastCovers[mediaId].orEmpty()) // a reopen shows the own covers at once
    val localCovers: StateFlow<Map<Int, File>> = _localCovers.asStateFlow()

    /** The last failed AniList edit or fetch, shown quietly; null when none. */
    val message = MutableStateFlow<String?>(null)

    val nearby = MutableStateFlow<NearbyView?>(null)
    private var nearbyAsked: Set<Int>? = null
    private var nearbyJob: Job? = null

    fun nearbyFirst(sourceId: Long): Boolean = chimahon.nearby.NearbyOrder.triedFirst(
        downloadPreferences.realDebridSourceOrder().get(),
        downloadPreferences.realDebridSourcesOff().get().toSet(),
        sourceId,
    )

    fun askNearby(wanted: Set<Int>, again: Boolean = false) {
        if (!again && wanted == nearbyAsked) return
        nearbyAsked = wanted
        nearbyJob?.cancel()
        if (wanted.isEmpty() || chimahon.nearby.NearbyOrder.NEARBY in downloadPreferences.realDebridSourcesOff().get()) {
            nearby.value = null
            return
        }
        nearbyJob = screenModelScope.launch(Dispatchers.IO) {
            val app = Injekt.get<Application>()
            chimahon.nearby.NearbyDevices.fromHub(app, 5 * 60_000L)
            val paired = chimahon.nearby.NearbyDevices.paired(app)
            if (paired.isEmpty()) {
                nearby.value = NearbyView(paired, emptyList(), emptyMap())
                return@launch
            }
            val reachable = chimahon.nearby.NearbyDevices.reachable(app)
            val client = chimahon.nearby.NearbyDevices.client(app)
            val has = mutableMapOf<Int, String>()
            reachable.forEach { d ->
                try {
                    wanted.sorted().filter { it !in has }.forEach { v -> client.have(d.address, d.name, mediaId, v)?.let { has[v] = d.name } }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.WARN) { "Nearby: ${d.name} did not answer /have: $e" }
                }
            }
            nearby.value = NearbyView(paired, reachable.map { it.name }, has)
        }
    }

    private var coverageJob: Job? = null

    init {
        screenModelScope.launch(Dispatchers.IO) {
            _sources.value = coverageService.sources()
            val e = entry.filterNotNull().first()
            loadCoverage(e, force = false)
            launch { val t0 = android.os.SystemClock.elapsedRealtime(); refreshEntry(); eu.kanade.tachiyomi.util.KumahonTiming.since("net: title AniList entry", t0) }
            // a title with every volume on the tablet asks MangaDex nothing
            if (GlassTitleState.needsMangaDex(e.volumes, load.first { it.ready }.local?.volumes.orEmpty())) {
                _covers.value = volumeCovers.get(e)
                    .filterKeys { it % 1.0 == 0.0 }
                    .mapKeys { it.key.toInt() }
            }
        }
        // chimahon: a job of this title that ended may have corrected the coverage cache (a pack held less, a link is
        // gone): read it again, so the next fetch dialog plans from the corrected coverage
        screenModelScope.launch {
            var unfinished = emptySet<java.util.UUID>()
            rows.collect { list ->
                val now = list.filter { it.state == RealDebridQueue.State.QUEUED || it.state == RealDebridQueue.State.RUNNING }
                    .mapTo(mutableSetOf()) { it.workId }
                if (!now.containsAll(unfinished)) entry.value?.let { loadCoverage(it, force = false) }
                unfinished = now
            }
        }
        // chapter rows = the folder, once per open (a fetch that landed while the page was closed, files copied in)
        screenModelScope.launch(Dispatchers.IO) {
            LocalSeriesSync.sync(local.filterNotNull().first().manga.id)
        }
        // again only when the set of volume files changes, not when one is read
        screenModelScope.launch {
            local.filterNotNull()
                .map { l ->
                    l.manga.id to l.volumes.mapNotNull { v ->
                        l.chapters.firstOrNull { it.id == v.chapterId }?.let { v.number to it }
                    }.toMap()
                }
                .distinctUntilChangedBy { (mangaId, chapters) -> mangaId to chapters.mapValues { it.value.id } }
                .collectLatest { (mangaId, chapters) ->
                    _localCovers.update { covers -> covers.filterKeys { it in chapters } }.also { lastCovers[mediaId] = _localCovers.value }
                    // covers land in one update per 300 ms, not one recomposition per file
                    val pending = java.util.concurrent.ConcurrentHashMap<Int, File>()
                    fun flush() {
                        val batch = pending.toMap()
                        batch.keys.forEach { pending.remove(it) }
                        if (batch.isNotEmpty()) _localCovers.update { it + batch }.also { lastCovers[mediaId] = _localCovers.value }
                    }
                    kotlinx.coroutines.coroutineScope {
                        val flusher = launch { while (true) { kotlinx.coroutines.delay(300); flush() } }
                        LocalVolumeCovers.load(mangaId, chapters) { n, file -> pending[n] = file }
                        flusher.cancel()
                        flush()
                    }
                }
        }
    }

    /**
     * The local series of this title: the one with its AniList track (several: the one with most volumes); else a
     * local library series with no AniList track whose title or folder matches the entry's names
     * ([AniListLibrary.match]), linked to it when logged in so the next open (and the library) finds it by track.
     */
    private suspend fun resolveLocal(aniListTracks: List<DomainTrack>, e: AniListLibraryEntry?): Pair<Manga, DomainTrack?>? {
        val linked = aniListTracks.filter { it.remoteId == mediaId }
            .mapNotNull { t -> getManga.await(t.mangaId)?.takeIf { it.source == LocalSource.ID }?.let { it to t } }
        if (linked.size > 1) {
            return linked.map { it to chapterRepository.getChapterByMangaId(it.first.id).size }.maxBy { it.second }.first
        }
        linked.firstOrNull()?.let { return it }
        if (e == null) return null
        val tracked = aniListTracks.mapTo(mutableSetOf()) { it.mangaId }
        val manga = getFavorites.await()
            .filter { it.source == LocalSource.ID && it.id !in tracked }
            .firstOrNull { m -> AniListLibrary.match(listOf(m.title, m.url), listOf(e)) != null }
            ?: return null
        if (!linkTried) {
            linkTried = true
            screenModelScope.launch(Dispatchers.IO) {
                runCatching { library.link(manga.id, mediaId, e.romaji ?: e.titles.first(), (e.chapters ?: 0).toLong()) }
                    .onFailure { logcat(LogPriority.WARN, it) { "AniList link failed: ${manga.id} -> $mediaId" } }
            }
        }
        return manga to null
    }

    /**
     * One fetch of this list entry from AniList per open, so "On AniList: Vol. N" is not a stale cache. Logged out,
     * not on the list, an edit in flight or any failure: the cache stays.
     */
    private suspend fun refreshEntry() {
        val anilist = trackerManager.aniList
        if (!anilist.isLoggedIn || !onList) return
        // at most once a day per title (his own edits update the cache from AniList's answer already)
        if (eu.kanade.tachiyomi.util.DayCache.get("entry", mediaId.toString()) != null) return
        try {
            val probe = Track.create(anilist.id).apply {
                manga_id = 0L
                remote_id = mediaId
            }
            val (remote, volumes) = anilist.findWithVolumes(probe)
                ?: return
            if (pending.value != null) return
            val cached = library.entries.value.firstOrNull { it.mediaId == mediaId } ?: return
            library.replace(
                cached.copy(
                    status = GlassTitleState.listStatus(remote.status) ?: cached.status,
                    progress = remote.last_chapter_read.toInt(),
                    progressVolumes = volumes,
                    score = remote.score.toInt(),
                ),
            )
            eu.kanade.tachiyomi.util.DayCache.put("entry", mediaId.toString(), "")
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            logcat(LogPriority.WARN, ex) { "AniList entry refresh failed: $mediaId" }
        }
    }

    /** "Refresh sources": every enabled source asked again; cards keep their last answer until the new one comes. */
    fun refreshSources() {
        val e = entry.value ?: return
        screenModelScope.launch(Dispatchers.IO) {
            _sources.value = coverageService.sources()
            loadCoverage(e, force = true)
            nearbyAsked?.let { askNearby(it, again = true) }
        }
    }

    private fun loadCoverage(e: AniListLibraryEntry, force: Boolean) {
        coverageJob?.cancel()
        coverageJob = screenModelScope.launch {
            coverageService.forTitle(e, force).collect { c -> _coverage.update { it + (c.sourceId to c) } }
        }
    }

    /** Queues [volumes] (packs once) from [order] ([GlassTitleState.fetchOrder]). False when no source has any. */
    fun fetch(volumes: Collection<Int>, order: List<Coverage>): Boolean {
        val e = entry.value ?: return false
        return queue.enqueueAll(e, volumes, order).isNotEmpty()
    }

    fun cancel(volume: Int) {
        screenModelScope.launch { queue.cancel(mediaId, volume) }
    }

    /** The chapters of the volumes [numbers] that are on the tablet. */
    private fun chaptersOf(numbers: Collection<Int>): List<Chapter> {
        val l = local.value ?: return emptyList()
        // every chapter of those volumes, not only the deduped one: a second copy left read keeps the volume read
        return l.chapters.filter { c -> GlassTitleState.volumeNumber(c)?.let { it in numbers } == true }
    }

    /**
     * Marks the volumes [numbers] read or unread. Read also sends the highest one to AniList as the reader does
     * (TrackChapter: volumes read, only when the "update progress after reading" setting is on; unread never lowers it).
     */
    fun setRead(numbers: Collection<Int>, read: Boolean) {
        val chapters = chaptersOf(numbers)
        val l = local.value ?: return
        if (chapters.isEmpty()) return
        val highest = l.volumes.filter { it.number in numbers }.maxOfOrNull { it.number } ?: return
        val ids = chapters.map { it.id.toString() }
        markedUnread.set(if (read) markedUnread.get() - ids.toSet() else markedUnread.get() + ids)
        volumeScope.launch { // outlives the page
            setReadStatus.await(read, *chapters.toTypedArray())
            if (read && trackPreferences.autoUpdateTrack().get()) {
                trackChapter.await(Injekt.get<Application>(), l.manga.id, highest.toDouble())
            }
        }
    }

    fun setBookmark(numbers: Collection<Int>, bookmarked: Boolean) {
        val updates = chaptersOf(numbers).filter { it.bookmark != bookmarked }.map { ChapterUpdate(id = it.id, bookmark = bookmarked) }
        screenModelScope.launch(Dispatchers.IO) { updateChapter.awaitAll(updates) }
    }

    // Title-level actions of the "More" menu (what the classic page did for a local series)

    /** The series row as it is now (an edit makes [local]'s copy stale). */
    suspend fun freshManga(): Manga? = local.value?.manga?.let { getManga.await(it.id) }

    /** Categories with the series' own ticked. */
    suspend fun categorySelection(): ImmutableList<CheckboxState<Category>>? {
        val manga = local.value?.manga ?: return null
        val mine = getCategories.await(manga.id).map { it.id }
        return getCategories.await().filterNot { it.isSystemCategory }
            .mapAsCheckboxState { it.id in mine }.toImmutableList()
    }

    fun setCategories(ids: List<Long>) {
        val manga = local.value?.manga ?: return
        screenModelScope.launch(Dispatchers.IO) { setMangaCategories.await(manga.id, ids) }
    }

    /** "Edit info" for a local series, as the classic page saves it (the series folder's details file and the row). */
    fun updateInfo(
        title: String?,
        author: String?,
        artist: String?,
        thumbnailUrl: String?,
        description: String?,
        tags: List<String>?,
        status: Long?,
    ) {
        val manga = local.value?.manga ?: return
        val newTitle = if (title.isNullOrBlank()) manga.url else title.trim()
        val edited = manga.copy(
            ogTitle = newTitle,
            ogAuthor = author?.trimOrNull(),
            ogArtist = artist?.trimOrNull(),
            ogThumbnailUrl = thumbnailUrl?.trimOrNull(),
            ogDescription = description?.trimOrNull(),
            ogGenre = tags?.nullIfEmpty(),
            ogStatus = status ?: 0,
            lastUpdate = manga.lastUpdate + 1,
        )
        (Injekt.get<SourceManager>().get(LocalSource.ID) as LocalSource).updateMangaInfo(edited.toSManga())
        screenModelScope.launchNonCancellable {
            updateManga.await(
                MangaUpdate(
                    edited.id,
                    title = newTitle,
                    author = author?.trimOrNull(),
                    artist = artist?.trimOrNull(),
                    thumbnailUrl = thumbnailUrl?.trimOrNull(),
                    description = description?.trimOrNull(),
                    genre = tags,
                    status = status,
                ),
            )
        }
    }

    /** What a delete did, in volumes ([failed] = files that could not be removed) and bytes freed. */
    data class DeleteResult(val deleted: Int, val failed: Int, val freed: Long)

    /**
     * The chapters of the cells shown for [numbers] (by chapter id: a hidden copy, a "Vol. 3.5" or a range file that
     * reads as the same number is not one of them) and their files in the series folder (url = "folder/file").
     */
    private fun volumeFiles(numbers: Set<Int>): List<Pair<Chapter, UniFile>> {
        val l = local.value ?: return emptyList()
        val ids = l.volumes.filter { it.number in numbers }.mapTo(mutableSetOf()) { it.chapterId }
        val chapters = l.chapters.filter { it.id in ids }
        val dir = chapters.firstOrNull()?.url?.substringBefore('/') ?: return emptyList()
        val byName = Injekt.get<LocalSourceFileSystem>().getFilesInMangaDirectory(dir).associateBy { it.name }
        return chapters.mapNotNull { c -> byName[c.url.substringAfter('/')]?.let { c to it } }
    }

    private fun UniFile.bytes(): Long = if (isDirectory) listFiles().orEmpty().sumOf { it.bytes() } else length()

    /** Bytes the files of [numbers] take (archives, epubs, folder contents). IO. */
    suspend fun sizeOf(numbers: Set<Int>): Long = withContext(Dispatchers.IO) {
        runCatching { volumeFiles(numbers).sumOf { it.second.bytes() } }.getOrDefault(0L)
    }

    /**
     * Deletes the files of [numbers] and nothing else: chapter rows, read state and tracking stay (a sync would drop
     * the rows, so none runs). Runs in the model's scope, [onDone] gets the result on the main thread. A storage error
     * counts every volume as failed.
     */
    fun deleteVolumes(numbers: Set<Int>, onDone: (DeleteResult) -> Unit) {
        screenModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val gone = mutableMapOf<String, Long>()
                var failed = 0
                var freed = 0L
                try {
                    volumeFiles(numbers).forEach { (c, f) ->
                        val size = f.bytes()
                        if (f.delete()) {
                            freed += size
                            gone[c.url] = c.dateUpload
                        } else {
                            failed++
                            if (f.exists()) {
                                logcat(LogPriority.WARN) { "Volume file not fully deleted: ${c.url} (${f.bytes()} of $size bytes left)" }
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.WARN, e) { "Deleting volume files failed: $numbers" }
                    failed = numbers.size - gone.size // replaces the loop's count: every volume not gone failed
                }
                // a folder volume that lost only some files still counts as failed above, and stays shown
                deletedUrls.update { it + gone }
                DeleteResult(gone.size, failed, freed)
            }
            onDone(result)
        }
    }

    // AniList edits

    fun setStatus(status: String) = edit(status = status, score = null)

    /** [stars] 1..5; the current star again clears the score. */
    fun setStars(stars: Int) {
        val e = entry.value ?: return
        val fiveStar = if (trackPreferences.anilistScoreType().get() == Anilist.POINT_5) { s: Int -> trackerManager.aniList.indexToScore(s).toInt() } else null
        edit(status = null, score = GlassTitleState.starScore(stars, e.score, fiveStar))
    }

    /** Where the "volumes read" write stands; [Failed.back] is the number that is still on AniList. */
    sealed interface VolumeSave {
        data object Idle : VolumeSave
        data class Saving(val n: Int) : VolumeSave
        data class Saved(val n: Int) : VolumeSave
        data class Failed(val n: Int, val back: Int) : VolumeSave
    }

    val volumeSave = MutableStateFlow<VolumeSave>(VolumeSave.Idle)
    private var volumeJob: Job? = null

    /** The -/+ number still waiting out its debounce; [flushVolume] sends it now. */
    private var queuedVolume: Int? = null

    /** AniList writes one at a time: a status/star edit and a volume save must not undo each other. */
    private val writeLock = Mutex()

    /** Volume writes outlive the screen: leaving within the debounce must not drop a tap (no app scope in the repo). */
    private val volumeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** AniList's saved volumes read (the cache, never the optimistic number). */
    val savedVolumes: StateFlow<Int> = library.entries
        .map { library.get(mediaId)?.progressVolumes ?: 0 }
        .stateIn(screenModelScope, SharingStarted.Eagerly, library.get(mediaId)?.progressVolumes ?: 0)

    fun resetVolumeSave() {
        volumeSave.value = VolumeSave.Idle
    }

    /** Sends the debounced -/+ number now (popover dismissed, panel left). */
    fun flushVolume() {
        queuedVolume?.let { setVolume(it, debounce = false) }
    }

    /**
     * Sets AniList's volumes read to [n], up or down. [debounce]: quick taps of -/+ make one write (the last one);
     * the slider's release writes at once. Failure drops the optimistic number (the control reverts).
     */
    fun setVolume(n: Int, debounce: Boolean = false) {
        val e = entry.value ?: return
        volumeJob?.cancel()
        val back = library.get(mediaId)?.progressVolumes ?: e.progressVolumes
        val mine = e.copy(progressVolumes = n)
        // shown at once, before the debounce: the popover's number and the next tap's base stay on n
        pending.value = mine
        queuedVolume = if (debounce) n else null
        val job = volumeScope.launch(start = CoroutineStart.LAZY) {
            try {
                if (debounce) delay(600)
                queuedVolume = null
                volumeSave.value = VolumeSave.Saving(n)
                writeLock.withLock {
                    val track = write(null, null, volumes = n)
                    val status = GlassTitleState.listStatus(track.status)
                    library.get(mediaId)?.let { library.replace(it.copy(progressVolumes = n, status = status ?: it.status)) }
                        ?: library.refresh()
                }
                volumeSave.value = VolumeSave.Saved(n)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                logcat(LogPriority.WARN, ex) { "AniList volumes failed: $mediaId" }
                volumeSave.value = VolumeSave.Failed(n, back)
            } finally {
                // a newer tap owns pending now: only the latest job clears it
                if (volumeJob === coroutineContext[Job]) pending.compareAndSet(mine, null)
            }
        }
        volumeJob = job
        job.start()
    }

    /** "+ Home": on the list as Plan to read. */
    fun addToHome() = setStatus("PLANNING")

    private fun edit(status: String?, score: Int?) {
        val e = entry.value ?: return
        val mine = e.copy(status = status ?: e.status, score = score ?: e.score)
        pending.value = mine
        message.value = null
        // volumeScope: waiting on writeLock behind a volume save must not be cancelled when the page closes
        volumeScope.launch {
            try {
                writeLock.withLock {
                    val track = write(status, score)
                    val updated = library.get(mediaId)?.copy(
                        status = GlassTitleState.listStatus(track.status) ?: status ?: e.status,
                        score = track.score.toInt(),
                        updatedAt = System.currentTimeMillis() / 1000,
                    )
                    if (updated != null) library.replace(updated) else library.refresh()
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                logcat(LogPriority.WARN, ex) { "AniList edit failed: $mediaId" }
                message.value = ex.message ?: ex.javaClass.simpleName
            } finally {
                pending.compareAndSet(mine, null)
            }
        }
    }

    /**
     * One AniList write through the tracker. With a local series its track row is used (and saved again), so progress
     * stays volumes; without one, an in-memory track by media id (manga id 0 = not local, so the tracker sends the
     * chapter progress it just read back from AniList, unchanged). Not on the list yet → the tracker's bind adds it.
     */
    private suspend fun write(status: String?, score: Int?, volumes: Int? = null): Track {
        val anilist = trackerManager.aniList
        check(anilist.isLoggedIn) { "Not logged in to AniList" }
        val localTrack = local.value?.track
        val track = localTrack?.toDbTrack() ?: Track.create(anilist.id).apply {
            manga_id = 0L
            remote_id = mediaId
            title = entry.value?.let { it.romaji ?: it.native }.orEmpty()
            tracking_url = AniListClient.mangaUrl(mediaId)
        }
        if (onList) anilist.refresh(track) else anilist.bind(track, hasReadChapters = false)
        val before = track.status to track.score
        status?.let { track.status = GlassTitleState.trackerStatus(it) }
        score?.let { track.score = it.toDouble() }
        if (before != (track.status to track.score)) anilist.update(track)
        // volumes read as given (Anilist.updateVolumes only raises); the local track row keeps the same number
        volumes?.let {
            anilist.writeVolumes(track, it)
            track.last_chapter_read = it.toDouble()
        }
        if (localTrack != null) track.toDomainTrack(idRequired = false)?.let { insertTrack.await(it) }
        return track
    }

    private companion object {
        // ponytail: kept for the app's life, one small entry per title opened; a stale one is replaced within ~0.2 s
        val lastLocal = java.util.concurrent.ConcurrentHashMap<Long, Local>()
        val lastReadBytes = java.util.concurrent.ConcurrentHashMap<Long, Long>()
        val lastCovers = java.util.concurrent.ConcurrentHashMap<Long, Map<Int, File>>()
    }
}
