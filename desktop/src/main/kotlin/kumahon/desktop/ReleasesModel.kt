package kumahon.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chimahon.fetch.FetchJob
import chimahon.fetch.FetchPlan
import chimahon.fetch.RdSources
import chimahon.releases.AutoFetchPlan
import chimahon.releases.FetchAttempt
import chimahon.releases.JdkReleaseHttp
import chimahon.releases.KodanshaCalendar
import chimahon.releases.NdlBackoff
import chimahon.releases.ReleaseRun
import chimahon.releases.ReleaseSchedule
import chimahon.releases.ReleaseState
import chimahon.releases.ReleaseStore
import chimahon.releases.RunLogStore
import chimahon.releases.WatchedSeries
import eu.kanade.tachiyomi.data.coverage.Coverage
import eu.kanade.tachiyomi.data.coverage.CoverageMatch
import eu.kanade.tachiyomi.data.releases.WatchList
import eu.kanade.tachiyomi.ui.glass.releases.GlassReleases
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

val JST: ZoneId = ZoneId.of("Asia/Tokyo")

class ReleasesModel(
    dir: File,
    private val library: File,
    private val lib: LibraryModel,
    private val sources: SourcesModel,
    private val fetch: FetchService,
    private val scope: CoroutineScope,
    private val today: () -> LocalDate = { LocalDate.now(JST) },
) {
    private val store = ReleaseStore(File(dir, "releases/releases.json")) { System.err.println(it) }
    private val runs = RunLogStore(File(dir, "releases/runs.json"))
    private val gate = chimahon.releases.OneAtATime()
    private val order = RdSources.all.map { it.id }

    var state by mutableStateOf(store.get())
        private set
    var seen by mutableStateOf(runs.get().seenDay)
        private set
    var checking by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun start() {
        fetch.onEnded = ::jobEnded
        scope.launch(Dispatchers.IO) {
            delay(START_DELAY_MS)
            while (true) {
                val mode = ReleaseSchedule.due(runs.get(), LocalDateTime.now())
                if (mode != null && lib.entries.isNotEmpty()) check(mode)
                delay(POLL_MS)
            }
        }
    }

    fun checkNow() { scope.launch(Dispatchers.IO) { check("now") } }


    fun badge(): Int = GlassReleases.newCount(state, today(), seen)

    private fun saving(what: String, block: () -> Unit) {
        scope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lib.message = "Could not save $what: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    fun markSeen() = saving("Releases") { runs.update { it.copy(seen = today().toString()) }; seen = today() }

    private fun hasFileHere(id: Long) = lib.titles().firstOrNull { it.entry?.mediaId == id }?.cells()?.any { it.file != null } == true

    fun autoOn(id: Long): Boolean = AutoFetchPlan.pcOn(state.series.firstOrNull { it.anilistId == id }, state.rows, hasFileHere(id))

    fun watched(id: Long): Boolean = state.series.any { it.anilistId == id && it.status == chimahon.releases.WatchStatus.READING && it.watching != false }

    fun setAuto(id: Long, on: Boolean) = saving("the auto-fetch switch") {
        store.update { s -> s.copy(series = s.series.map { if (it.anilistId == id) it.copy(autoFetch = on) else it }) }
        state = store.get()
    }

    fun clearEvents() = saving("Releases") {
        store.update { it.copy(pendingEvents = emptyList()) }
        state = store.get()
    }

    fun attention(): List<FetchAttempt> = AutoFetchPlan.gaveUp(state.attempts, state.series)

    fun fetchVolume(id: Long, vol: Int) {
        scope.launch(Dispatchers.IO) {
            val entry = lib.entries.firstOrNull { it.mediaId == id } ?: return@launch
            val title = lib.titles().firstOrNull { it.entry?.mediaId == id } ?: return@launch
            val spec = FetchPlan.forVolume(vol, inOrder(sources.fresh(entry)))
            if (spec == null) { lib.message = "No source has vol. $vol"; return@launch }
            if (!fetch.hasToken()) { lib.message = NO_TOKEN; return@launch }
            fetch.enqueue(id, entry.native ?: entry.romaji ?: title.name, targetFolder(title, lib.links), listOf(spec))
            lib.message = "Queued vol. $vol: see Downloads"
        }
    }

    private fun inOrder(list: List<Coverage>) = CoverageMatch.ordered(list, order)

    private suspend fun check(mode: String) {
        if (lib.entries.isEmpty()) return
        gate.tryRun {
            checking = true
            var note: String? = null
            try {
                run(mode)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                note = e.message ?: e.toString()
                System.err.println("releases $mode: $e")
            } finally {
                runCatching { store.update { it.copy(lastRunAt = System.currentTimeMillis(), lastRunKind = mode, lastError = note) } }
                val now = System.currentTimeMillis()
                runCatching {
                    runs.update {
                        when {
                            note != null -> it.copy(failedAt = now, failures = it.failures + 1)
                            mode == "daily" -> it.copy(dailyAt = now, failedAt = null, failures = 0)
                            else -> it.copy(fullAt = now, dailyAt = now, failedAt = null, failures = 0)
                        }
                    }
                }.onFailure { System.err.println("releases run log: $it") }
                state = store.get()
                error = note
                checking = false
            }
        }
    }

    private suspend fun run(mode: String) {
        val now = Instant.now()
        val day = now.atZone(JST).toLocalDate()
        val entries = lib.entries
        val watchedEntries = entries.filter { WatchList.statusOf(it.status) != null }
        val titles = lib.titles().filter { it.entry != null }.associateBy { it.entry!!.mediaId }
        val local = HashMap<Long, Set<Int>>()
        val read = HashMap<Long, Set<Int>>()
        for (e in watchedEntries) {
            val t = titles[e.mediaId] ?: continue
            val cells = t.cells()
            local[e.mediaId] = cells.filter { it.file != null }.mapTo(sortedSetOf()) { it.number }
            read[e.mediaId] = cells.filter { it.state == Tile.READ && it.file != null }.mapTo(sortedSetOf()) { it.number }
        }
        val localMax = local.mapValues { it.value.maxOrNull() ?: 0 }
        val rowsBefore = store.get().rows
        val seeded = rowsBefore.isNotEmpty()
        val series = WatchList.build(entries, localMax, store.get().series).filter { it.watching != false }
        val listIds = if (mode == "daily") WatchList.dailyListings(series, rowsBefore, day) else series.mapTo(mutableSetOf()) { it.anilistId }
        val covIds = WatchList.dailyCoverage(series, rowsBefore, day, local)
        val http = JdkReleaseHttp()
        val kodansha = KodanshaCalendar(http)
        val backoff = NdlBackoff()
        for (chunk in series.chunked(CHUNK).ifEmpty { listOf(emptyList()) }) {
            val listings = ReleaseRun.collect(chunk.filter { it.anilistId in listIds }, day, http, kodansha, backoff, { delay(PAUSE_MS) }) { System.err.println(it) }
            val coverage = coverage(chunk.filter { it.anilistId in covIds }, rowsBefore, day)
            ReleaseRun.applyChunk(store, now, entries, localMax, chunk.mapTo(mutableSetOf()) { it.anilistId }, listings, coverage, local, read)
            state = store.get()
        }
        if (seeded && fetch.hasToken()) autoFetch(day)
        state = store.get()
    }

    private suspend fun coverage(series: List<WatchedSeries>, rows: List<chimahon.releases.VolumeRow>, day: LocalDate): Map<Long, Map<Int, String>> {
        val out = LinkedHashMap<Long, Map<Int, String>>()
        for (s in series) {
            val entry = lib.entries.firstOrNull { it.mediaId == s.anilistId } ?: continue
            try {
                out[s.anilistId] = WatchList.bestSources(sources.fresh(entry, WatchList.forceCoverage(s, rows, day)), order)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                System.err.println("coverage failed for ${s.anilistId}: $e")
            }
            delay(PAUSE_MS)
        }
        return out
    }

    private suspend fun autoFetch(day: LocalDate) {
        val active = fetch.queue.jobs().filter { it.state == FetchJob.State.QUEUED || it.state == FetchJob.State.RUNNING }
            .flatMap { j -> j.volumes.map { j.mediaId to it } }.toSet()
        store.update { it.copy(attempts = AutoFetchPlan.prune(AutoFetchPlan.expire(it.attempts, day, active), it.rows)) }
        val s = store.get()
        val here = lib.titles().filter { t -> t.entry != null && t.cells().any { it.file != null } }.mapTo(HashSet()) { it.entry!!.mediaId }
        val wanted = AutoFetchPlan.candidates(s.series, s.rows) { AutoFetchPlan.pcOn(it, s.rows, it.anilistId in here) }.filterNot { it in active }
        if (wanted.isEmpty()) return
        val doneToday = AutoFetchPlan.fetchedToday(s, day)
        val picked = AutoFetchPlan.pick(wanted, s.attempts, day, unmetered = true, freeBytes = free(), fetchedToday = doneToday)
        var queued = 0
        for ((id, vol) in picked) {
            if (doneToday + queued >= AutoFetchPlan.MAX_PER_DAY) break
            val entry = lib.entries.firstOrNull { it.mediaId == id } ?: continue
            val title = lib.titles().firstOrNull { it.entry?.mediaId == id } ?: continue
            val tried = s.attempts.firstOrNull { it.anilistId == id && it.vol == vol }?.tried.orEmpty().toSet()
            var spec: chimahon.fetch.FetchSpec? = null
            try {
                val order = inOrder(sources.fresh(entry)).filterNot { it.sourceId in tried }
                spec = FetchPlan.single(vol, order)
                if (spec == null && FetchPlan.forVolume(vol, order) != null) continue
                if (spec != null && (spec.volumes.any { (id to it) in active } || doneToday + queued + spec.volumes.size > AutoFetchPlan.MAX_PER_DAY)) continue
                if (spec != null) fetch.enqueue(id, entry.native ?: entry.romaji ?: title.name, targetFolder(title, lib.links), listOf(spec))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                spec = null
                System.err.println("auto-fetch $id vol $vol: $e")
            }
            store.update { cur ->
                val q = AutoFetchPlan.queued(cur.attempts, id, vol, spec?.source, day)
                cur.copy(attempts = if (spec == null) AutoFetchPlan.ended(q, id, listOf(vol), emptyList(), cancelled = false, sources = emptyList()).attempts else q)
            }
            queued += spec?.volumes?.size ?: 0
        }
        if (queued > 0) store.update { cur -> AutoFetchPlan.counted(cur, day, queued).let { (d, n) -> cur.copy(fetchDay = d, fetchCount = n) } }
    }

    private fun free(): Long = runCatching { library.apply { mkdirs() }.usableSpace }.getOrDefault(-1)

    private fun jobEnded(job: FetchJob, delivered: List<Int>, cancelled: Boolean) {
        runCatching {
            if (store.get().attempts.none { it.pending && it.anilistId == job.mediaId && it.vol in job.volumes }) return
            val used = listOf(job.source, job.servedBy).filterNotNull() + job.fallbacks.map { it.source }
            store.update { s -> s.copy(attempts = AutoFetchPlan.ended(s.attempts, job.mediaId, job.volumes, delivered, cancelled, used).attempts) }
            state = store.get()
        }.onFailure { System.err.println("auto-fetch report: $it") }
    }

    companion object {
        const val START_DELAY_MS = 20_000L
        const val POLL_MS = 30 * 60_000L
        const val PAUSE_MS = 1_000L
        const val CHUNK = 8
    }
}
