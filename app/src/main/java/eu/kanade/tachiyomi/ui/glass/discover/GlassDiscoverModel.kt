package eu.kanade.tachiyomi.ui.glass.discover

import tachiyomi.core.common.util.lang.withIOContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.data.anilist.AniListLibrary
import chimahon.anilist.AniListLibraryEntry
import eu.kanade.tachiyomi.data.track.TrackerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.put
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.random.Random

enum class DiscoverTab { PICK, DUEL, BROWSE }

/** Discover page state; lives as long as the glass shell (created on the first Discover visit). */
class GlassDiscoverModel(
    private val aniList: AniListLibrary = Injekt.get(),
    private val trackerManager: TrackerManager = Injekt.get(),
    private val uiPreferences: UiPreferences = Injekt.get(),
) : ScreenModel {

    private val random = Random.Default

    /** One AniList request at a time (rate limit 30/min). */
    private val gate = Mutex()

    val loggedIn: Boolean get() = trackerManager.aniList.isLoggedIn

    /** For the pages: signing in from the card redraws them. */
    val loggedInState: StateFlow<Boolean> = trackerManager.aniList.isLoggedInFlow
        .stateIn(screenModelScope, SharingStarted.Eagerly, trackerManager.aniList.isLoggedIn)

    var tab by mutableStateOf(DiscoverTab.PICK)

    /** Quiet line for the last failed AniList call; what is shown stays. */
    var error by mutableStateOf<String?>(null)
        private set

    val entries: StateFlow<List<AniListLibraryEntry>?> = flow { emitAll(aniList.entries) } // first access reads the cache file
        .flowOn(Dispatchers.IO)
        .stateIn(screenModelScope, SharingStarted.Eagerly, null)

    private val recs = MutableStateFlow(Recs())
    val recommendedBy: StateFlow<Map<Long, String>> = recs.map { it.by }
        .stateIn(screenModelScope, SharingStarted.Eagerly, emptyMap())

    private val notForMePref = uiPreferences.discoverNotForMe()
    val hidden: StateFlow<Set<Long>> = notForMePref.changes()
        .map { s -> s.mapNotNullTo(HashSet()) { it.toLongOrNull() } }
        .stateIn(screenModelScope, SharingStarted.Eagerly, emptySet())

    /** null until the list cache is read; recommendations join the candidates when the list has fewer than 20. */
    val ranking: StateFlow<NextVolumeRanking?> = combine(entries, recs) { list, r ->
        list?.let {
            val nv = NextVolumeRanking(it)
            if (nv.ranked.size < 20 && r.extra.isNotEmpty()) NextVolumeRanking(it, r.extra) else nv
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(screenModelScope, SharingStarted.Eagerly, null)

    // Pick for me
    var pickId by mutableStateOf<Long?>(null)
        private set
    var pickCount by mutableStateOf(0)
        private set
    var adding by mutableStateOf(emptySet<Long>())
        private set

    /** A pick when there is none (first visit, or the shown one left the candidates). */
    fun ensurePick() {
        val nv = ranking.value ?: return
        if (nv.ranked.none { it.mediaId == pickId && it.mediaId !in hidden.value }) next()
    }

    fun next() {
        val nv = ranking.value ?: return
        pickId = nv.pick(hidden.value, pickId, random)?.mediaId
        if (pickId != null) pickCount++
    }

    fun notForMe(mediaId: Long) {
        notForMePref.set(notForMePref.get() + mediaId.toString())
        // the pref flow updates later: pick now without it
        val nv = ranking.value ?: return
        pickId = nv.pick(hidden.value + mediaId, mediaId, random)?.mediaId
        if (pickId != null) pickCount++
    }

    /** "+ Home": Plan to read on AniList, then the list cache is refreshed. */
    fun addHome(entry: AniListLibraryEntry) {
        val id = entry.mediaId
        if (id in adding) return
        adding = adding + id
        screenModelScope.launch {
            gate.withLock {
                runCatching { trackerManager.aniList.core.savePlanning(id) }
                    .onSuccess {
                        error = null
                        aniList.refresh()
                    }
                    .onFailure { fail(it, "AniList + Home failed") }
            }
            adding = adding - id
        }
    }

    // Recommendations
    private var recsAsked = false

    /** Once per model: AniList recommendations of the 5 best-scored completed titles. */
    fun loadRecs() {
        val list = entries.value ?: return
        if (recsAsked || !loggedIn) return
        val top = list.filter { (it.status == "COMPLETED" || it.status == "REPEATING") && it.score > 0 }
            .sortedByDescending { it.score }
            .take(5)
        if (top.isEmpty()) return
        recsAsked = true
        screenModelScope.launch {
            gate.withLock {
                val t0 = android.os.SystemClock.elapsedRealtime()
                val key = top.map { it.mediaId }.toString()
                runCatching {
                    val saved = withIOContext { eu.kanade.tachiyomi.util.DayCache.get("recs", key) }
                    val body = saved ?: trackerManager.aniList.core.mangaRecommendations(top.map { it.mediaId })
                    parseRecs(body).also { if (saved == null) withIOContext { eu.kanade.tachiyomi.util.DayCache.put("recs", key, body) } }
                }
                    .also { eu.kanade.tachiyomi.util.KumahonTiming.since("net: Discover recommendations (ok=${it.isSuccess})", t0) }
                    .onSuccess { (pairs, adult) ->
                        adultAllowed = adult ?: adultAllowed
                        val names = top.associate { it.mediaId to NextVolumeRanking.name(it) }
                        val best = pairs.sortedByDescending { it.rating }.distinctBy { it.entry.mediaId }
                        recs.value = Recs(
                            by = best.mapNotNull { p -> names[p.from]?.let { p.entry.mediaId to it } }.toMap(),
                            extra = best.filter {
                                it.entry.status.isEmpty() && it.country == "JP" &&
                                    it.entry.format in setOf("MANGA", "ONE_SHOT") && (it.adult != true || adultAllowed == true)
                            }.map { it.entry },
                        )
                    }
                    .onFailure { fail(it, "AniList recommendations failed") }
            }
        }
    }

    // This or that
    var duel by mutableStateOf<Duel?>(null)
        private set

    fun startDuel() {
        duel = ranking.value?.duel(hidden.value, random)
    }

    fun choose(first: Boolean) {
        duel = duel?.choose(first)
    }

    // Browse
    var filters by mutableStateOf(BrowseFilters())
    var browse by mutableStateOf(BrowseState(BrowseFilters()))
        private set

    // ponytail: in memory, unbounded; a few dozen filter sets per session at most
    private val cache = HashMap<BrowseFilters, BrowseState>()
    private var adultAllowed: Boolean? = null
    private var browseStarted = false

    fun startBrowse() {
        if (browseStarted) return
        browseStarted = true
        screenModelScope.launch {
            snapshotFlow { filters }.debounce(400).collectLatest { f ->
                cache[f]?.let {
                    browse = it
                    return@collectLatest
                }
                browse = BrowseState(f, loading = true)
                loadPage(f, 1)
            }
        }
    }

    fun loadMore() {
        val b = browse
        if (b.loading || !b.hasNext || b.page == 0 || b.page >= 20) return
        browse = b.copy(loading = true)
        screenModelScope.launch { loadPage(b.filters, b.page + 1) }
    }

    private suspend fun loadPage(f: BrowseFilters, page: Int) {
        val result = gate.withLock {
            val t0 = android.os.SystemClock.elapsedRealtime()
            runCatching {
                val vars = f.variables(page, adultAllowed == true)
                val saved = withIOContext { eu.kanade.tachiyomi.util.DayCache.get("browse", vars.toString()) }
                val body = saved ?: trackerManager.aniList.core.browseManga(vars)
                parseBrowse(body).also { if (saved == null) withIOContext { eu.kanade.tachiyomi.util.DayCache.put("browse", vars.toString(), body) } }
            }.also { eu.kanade.tachiyomi.util.KumahonTiming.since("net: Discover browse page $page (ok=${it.isSuccess})", t0) }
        }
        result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        val cur = browse
        if (cur.filters != f) return
        result
            .onSuccess { p ->
                adultAllowed = p.adultAllowed ?: adultAllowed
                // a saved page (up to a day old) knows old list states: his list cache has the current ones
                val mine = aniList.entries.value.takeIf { it.isNotEmpty() }?.associate { it.mediaId to it.status }
                val now = if (mine == null) p.entries else p.entries.map { it.copy(status = mine[it.mediaId] ?: "") }
                val got = when (f.myList) {
                    MyList.ONLY_PLANNING -> now.filter { it.status == "PLANNING" }
                    MyList.HIDE -> now.filter { it.status.isEmpty() }
                    null -> now
                }
                val s = cur.copy(
                    entries = (cur.entries + got).distinctBy { it.mediaId },
                    page = page,
                    hasNext = p.hasNext,
                    loading = false,
                )
                browse = s
                cache[f] = s
                error = null
            }
            .onFailure {
                // no retry on scroll: changing a filter asks again
                browse = cur.copy(page = maxOf(cur.page, 1), hasNext = false, loading = false)
                fail(it, "AniList browse failed")
            }
    }

    private fun fail(e: Throwable, what: String) {
        if (e is CancellationException) throw e
        logcat(LogPriority.WARN, e) { what }
        error = e.message ?: e.javaClass.simpleName
    }

    companion object {
        fun parseBrowse(body: String): BrowsePage = DiscoverParse.parseBrowse(body)

        fun parseRecs(body: String): Pair<List<RecPair>, Boolean?> = DiscoverParse.parseRecs(body)
    }
}
