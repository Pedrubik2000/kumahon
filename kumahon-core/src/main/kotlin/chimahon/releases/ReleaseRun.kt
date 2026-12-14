package chimahon.releases

import chimahon.anilist.AniListLibraryEntry
import eu.kanade.tachiyomi.data.releases.WatchList
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.LocalDate

object ReleaseRun {
    const val MAX_PENDING = 200

    suspend fun collect(
        series: List<WatchedSeries>,
        today: LocalDate,
        http: ReleaseHttp,
        kodansha: KodanshaCalendar,
        ndlBackoff: NdlBackoff,
        pause: suspend () -> Unit,
        log: (String) -> Unit,
    ): Map<Long, List<Listing>> {
        if (series.isEmpty()) return emptyMap()
        val books = BooksOrJp(http)
        val ndl = NdlSearch(http)
        val out = LinkedHashMap<Long, List<Listing>>()
        for (s in series) {
            val all = mutableListOf<Listing>()
            var booksOk = false
            try {
                all += books.listings(s.jpTitle, today, s.lastKnownVol)
                booksOk = VolumeMatcher.match(s.jpTitle, s.lastKnownVol, all, s.publisher).isNotEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("books.or.jp failed for ${s.anilistId}: $e")
            }
            pause()
            try {
                all += kodansha.listings(s.jpTitle, today, s.lastKnownVol)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("kodansha failed: $e")
            }
            if (!booksOk && !ndlBackoff.tripped) {
                try {
                    all += ndl.listings(s.jpTitle, today, s.lastKnownVol)
                    ndlBackoff.succeeded()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("ndl failed for ${s.anilistId}: $e")
                    ndlBackoff.failed(e)
                    if (ndlBackoff.tripped) log("ndl throttled twice in a row: not asked again this run")
                }
                pause()
            }
            out[s.anilistId] = all
        }
        return out
    }

    fun applyChunk(
        store: ReleaseStore,
        now: Instant,
        entries: List<AniListLibraryEntry>,
        localMax: Map<Long, Int>,
        ids: Set<Long>,
        listings: Map<Long, List<Listing>>,
        coverage: Map<Long, Map<Int, String>>,
        local: Map<Long, Set<Int>>,
        read: Map<Long, Set<Int>>,
        log: (ReleaseEvent) -> Unit = {},
    ): Int {
        var events = 0
        store.update { cur ->
            val watch = WatchList.build(entries, localMax, cur.series)
            check(watch.isNotEmpty() || cur.series.isEmpty()) { "The AniList list has no watched title: the stored watch list is kept" }
            val r = ReleaseEngine().run(now, cur.copy(series = watch.filter { it.anilistId in ids && it.watching != false }), listings, coverage, local, read)
            events += r.events.size
            r.events.forEach(log)
            val watchedIds = watch.mapTo(hashSetOf()) { it.anilistId }
            r.state.copy(series = watch, rows = r.state.rows.filter { it.anilistId in watchedIds }, pendingEvents = (cur.pendingEvents + r.events).takeLast(MAX_PENDING))
        }
        return events
    }
}
