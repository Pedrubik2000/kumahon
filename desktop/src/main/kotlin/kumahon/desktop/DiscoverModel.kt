package kumahon.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chimahon.anilist.AniListClient
import chimahon.anilist.AniListLibraryEntry
import eu.kanade.tachiyomi.ui.glass.discover.BrowseFilters
import eu.kanade.tachiyomi.ui.glass.discover.BrowseState
import eu.kanade.tachiyomi.ui.glass.discover.DiscoverParse
import eu.kanade.tachiyomi.ui.glass.discover.MangaDetails
import eu.kanade.tachiyomi.ui.glass.discover.PlanningRule
import eu.kanade.tachiyomi.ui.glass.discover.SyncLru
import eu.kanade.tachiyomi.ui.glass.discover.Duel
import eu.kanade.tachiyomi.ui.glass.discover.MyList
import eu.kanade.tachiyomi.ui.glass.discover.NextVolumeRanking
import eu.kanade.tachiyomi.ui.glass.discover.Pick
import eu.kanade.tachiyomi.ui.glass.discover.Reason
import eu.kanade.tachiyomi.ui.glass.discover.Recs
import eu.kanade.tachiyomi.ui.glass.discover.StaffWorks
import eu.kanade.tachiyomi.ui.glass.discover.TitleLinks
import eu.kanade.tachiyomi.ui.glass.discover.TitleLinksParse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random

class DiscoverModel(private val lib: LibraryModel, private val client: AniListClient, private val scope: CoroutineScope, private val debounceMs: Long = 400) {
    private val random = Random.Default
    private val gate = Mutex()
    private var recs by mutableStateOf(Recs())
    private var recsAsked = false
    private var adultAllowed: Boolean? = null
    private var browseJob: Job? = null
    private val cache = SyncLru<BrowseFilters, BrowseState>(CACHED_FILTERS)
    private var pageJob: Job? = null

    var error by mutableStateOf<String?>(null)
        private set
    var note by mutableStateOf<String?>(null)
        private set
    var pickId by mutableStateOf<Long?>(null)
        private set
    var duel by mutableStateOf<Duel?>(null)
        private set
    var adding by mutableStateOf(emptySet<Long>())
        private set
    var filters by mutableStateOf(BrowseFilters())
        private set
    var browse by mutableStateOf(BrowseState(BrowseFilters()))
        private set

    val loggedIn: Boolean get() = lib.token != null

    private var rankingKey: Pair<List<AniListLibraryEntry>, Recs>? = null
    private var ranked: NextVolumeRanking? = null

    fun ranking(): NextVolumeRanking? {
        val list = lib.entries
        if (list.isEmpty()) return null
        val key = list to recs
        if (rankingKey?.first !== key.first || rankingKey?.second !== key.second) {
            val plain = NextVolumeRanking(list)
            ranked = if (plain.ranked.size < 20 && recs.extra.isNotEmpty()) NextVolumeRanking(list, recs.extra) else plain
            rankingKey = key
        }
        return ranked
    }

    fun pick(): Pick? = ranking()?.ranked?.firstOrNull { it.mediaId == pickId }

    fun reasons(p: Pick): List<Reason> = ranking()?.why(p, recs.by).orEmpty()

    fun ensurePick() {
        val nv = ranking() ?: return
        if (nv.ranked.none { it.mediaId == pickId }) next()
    }

    fun next() {
        pickId = ranking()?.pick(emptySet(), pickId, random)?.mediaId
    }

    fun startDuel() {
        duel = ranking()?.duel(emptySet(), random)
    }

    fun choose(first: Boolean) {
        duel = duel?.choose(first)
    }

    fun loadRecs() {
        val list = lib.entries
        if (recsAsked || !loggedIn || list.isEmpty()) return
        val top = list.filter { (it.status == "COMPLETED" || it.status == "REPEATING") && it.score > 0 }.sortedByDescending { it.score }.take(5)
        if (top.isEmpty()) return
        recsAsked = true
        scope.launch(Dispatchers.IO) {
            try {
                val body = gate.withLock { client.mangaRecommendations(top.map { it.mediaId }) }
                val (pairs, adult) = DiscoverParse.parseRecs(body)
                adultAllowed = adult ?: adultAllowed
                val names = top.associate { it.mediaId to NextVolumeRanking.name(it) }
                val best = pairs.sortedByDescending { it.rating }.distinctBy { it.entry.mediaId }
                recs = Recs(
                    by = best.mapNotNull { p -> names[p.from]?.let { p.entry.mediaId to it } }.toMap(),
                    extra = best.filter {
                        it.entry.status.isEmpty() && it.country == "JP" && it.entry.format in setOf("MANGA", "ONE_SHOT") && (it.adult != true || adultAllowed == true)
                    }.map { it.entry },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
                recsAsked = false
            }
        }
    }

    fun changeFilters(f: BrowseFilters) {
        filters = f
        browseJob?.cancel()
        pageJob?.cancel()
        browseJob = scope.launch(Dispatchers.IO) {
            delay(debounceMs)
            cache.get(f)?.let { browse = it; return@launch }
            browse = BrowseState(f, loading = true)
            loadPage(f, 1)
        }
    }

    fun startBrowse() {
        if (browse.page == 0 && !browse.loading) changeFilters(filters)
    }

    fun loadMore() {
        val b = browse
        if (b.loading || !b.hasNext || b.page == 0 || b.page >= MAX_PAGES) return
        browse = b.copy(loading = true)
        pageJob = scope.launch(Dispatchers.IO) { loadPage(b.filters, b.page + 1) }
    }

    private suspend fun loadPage(f: BrowseFilters, page: Int) {
        val result = try {
            Result.success(DiscoverParse.parseBrowse(gate.withLock { client.browseManga(f.variables(page, adultAllowed == true)) }))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        val cur = browse
        if (cur.filters != f) return
        result.onSuccess { p ->
            adultAllowed = p.adultAllowed ?: adultAllowed
            val mine = lib.entries.associate { it.mediaId to it.status }
            val now = p.entries.map { it.copy(status = mine[it.mediaId] ?: it.status) }
            val got = when (f.myList) {
                MyList.ONLY_PLANNING -> now.filter { it.status == "PLANNING" }
                MyList.HIDE -> now.filter { it.status.isEmpty() }
                null -> now
            }
            val s = cur.copy(entries = (cur.entries + got).distinctBy { it.mediaId }, page = page, hasNext = p.hasNext, loading = false)
            browse = s
            cache.put(f, s)
            error = null
        }.onFailure {
            browse = cur.copy(page = maxOf(cur.page, 1), hasNext = false, loading = false)
            error = it.message ?: it.javaClass.simpleName
        }
    }

    fun addPlanning(entry: AniListLibraryEntry) {
        val id = entry.mediaId
        if (id in adding) return
        note = null
        adding = adding + id
        scope.launch(Dispatchers.IO) {
            try {
                val current = gate.withLock { DiscoverParse.parseListStatus(client.listStatusOf(id)) }
                if (!PlanningRule.mayWrite(current)) {
                    note = "Already on your list"
                    browse = browse.copy(entries = browse.entries.map { if (it.mediaId == id) it.copy(status = current.orEmpty()) else it })
                    cache.clear()
                    lib.refresh()
                    return@launch
                }
                gate.withLock { client.savePlanning(id) }
                error = null
                note = null
                cache.clear()
                browse = browse.copy(entries = browse.entries.map { if (it.mediaId == id) it.copy(status = "PLANNING") else it })
                lib.refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Could not add to Plan to read: " + (e.message ?: e.javaClass.simpleName)
            } finally {
                adding = adding - id
            }
        }
    }

    suspend fun details(id: Long): MangaDetails? = try {
        withContext(Dispatchers.IO) { DiscoverParse.parseDetails(gate.withLock { client.mangaDetails(id) }) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        error = e.message ?: e.javaClass.simpleName
        null
    }

    private val linksCache = SyncLru<Long, TitleLinks>(30)

    fun cachedLinks(id: Long): TitleLinks? = linksCache.get(id)

    suspend fun links(id: Long): TitleLinks? =
        ask { TitleLinksParse.page(null, client.titleLinks(id, 1)) }?.also { linksCache.put(id, it) }

    suspend fun moreStaff(id: Long, old: TitleLinks): TitleLinks? =
        ask { TitleLinksParse.page(old, client.titleLinks(id, old.staffPage + 1)) }?.also { linksCache.put(id, it) }

    suspend fun works(staffId: Long, old: StaffWorks, adultAllowed: Boolean): StaffWorks? {
        val type = old.nextType ?: return null
        return ask { TitleLinksParse.works(old, type, client.staffWorks(staffId, type, old.nextPage), adultAllowed) }
    }

    private suspend fun <T> ask(block: suspend () -> T): T? = if (!loggedIn) null else try {
        withContext(Dispatchers.IO) { gate.withLock { block() } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    fun statusOf(id: Long): String = lib.entries.firstOrNull { it.mediaId == id }?.status.orEmpty()

    companion object {
        const val MAX_PAGES = 20
        const val CACHED_FILTERS = 20
    }
}
