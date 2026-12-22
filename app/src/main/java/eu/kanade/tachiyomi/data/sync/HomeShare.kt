package eu.kanade.tachiyomi.data.sync

import android.app.Application
import chimahon.anilist.PaceState
import chimahon.settings.KumahonSettings
import chimahon.settings.SharedHome
import chimahon.srs.SyncTrigger
import eu.kanade.tachiyomi.data.coverage.SourceCoverage
import eu.kanade.tachiyomi.data.pace.Pace
import eu.kanade.tachiyomi.ui.glass.GlassTitle
import eu.kanade.tachiyomi.ui.glass.GlassTitles
import eu.kanade.tachiyomi.ui.glass.ListFilter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

object HomeShare {
    val recorded = MutableStateFlow<Map<String, String>>(emptyMap())

    @Volatile var me: () -> String = { "" }

    private data class Titles(val done: Set<Long>, val unread: Set<Long>, val total: Map<Long, Int>)

    @Volatile private var titles: Titles? = null

    private fun myKey() = SharedHome.key(me())

    private fun others(all: Map<String, String> = recorded.value) =
        all.filterKeys { it != myKey() }.values.mapNotNull(SharedHome::decode)

    fun chapterParts() = others().map { it.chapters }

    @Volatile private var state: File? = null

    fun state(file: File) {
        state = file
    }

    fun load(state: File) {
        this.state = state
        recorded.value = KumahonSettings.recordedHome(state)
    }

    fun values(): Map<String, Any?> {
        state?.takeIf { recorded.value.isEmpty() }?.let(::load)
        val mine = myKey()
        val before = SharedHome.decode(recorded.value[mine]) ?: SharedHome.Part()
        return recorded.value + (mine to SharedHome.encode(mine(before)))
    }

    private fun mine(before: SharedHome.Part): SharedHome.Part {
        if (!Pace.loaded.isCompleted) return before
        val now = System.currentTimeMillis()
        val locks = Pace.all.value.filter { (key, state) -> key > 0 && state.on && state.lockUntil > now }.mapValues { it.value.lockUntil }
        val max = runCatching { Injekt.get<SourceCoverage>().freshMaxVolumes() }.getOrDefault(emptyMap())
        val t = titles ?: Titles(before.done, before.unread, before.total)
        return SharedHome.Part(locks, max, t.done, t.unread, t.total, ChapterSync.mine ?: before.chapters)
    }

    fun withOthers(own: Map<Long, PaceState>, all: Map<String, String>, now: Long): Map<Long, PaceState> {
        val others = SharedHome.locks(others(all), now)
        if (others.isEmpty()) return own
        return own + others.mapValues { (id, until) ->
            val s = own[id]
            if (s != null && s.locked(now) && s.lockUntil >= until) s else (s ?: PaceState()).copy(on = true, lockUntil = until)
        }
    }

    fun maxVolumes(own: Map<Long, Int>): Map<Long, Int> =
        SharedHome.max(others()).let { others -> others + own.mapValues { (id, v) -> maxOf(v, others[id] ?: 0) } }

    fun withElsewhere(list: List<GlassTitle>): List<GlassTitle> {
        val reading = list.filter { ListFilter.READING.matches(it) && it.localMangaId != null && it.volumesHere > 0 }
        val own = Titles(
            reading.filter { GlassTitles.isCaughtUp(it) }.mapTo(HashSet()) { it.mediaId },
            reading.filter { GlassTitles.hasUnreadHere(it) }.mapTo(HashSet()) { it.mediaId },
            reading.filter { (it.entry.volumes ?: 0) <= 0 }.mapNotNull { t -> t.total?.let { t.mediaId to it } }.toMap(),
        )
        if (own != titles) {
            titles = own
            val sent = SharedHome.decode(recorded.value[myKey()])
            if (sent == null || sent.done != own.done || sent.unread != own.unread || sent.total != own.total) SyncTrigger.quick(Injekt.get<Application>(), "home titles changed")
        }
        val parts = others()
        val done = SharedHome.done(parts)
        val unread = SharedHome.unread(parts)
        val total = SharedHome.total(parts)
        if (done.isEmpty() && unread.isEmpty() && total.isEmpty()) return list
        return list.map { t -> t.copy(doneElsewhere = t.mediaId in done, unreadElsewhere = t.mediaId in unread, totalElsewhere = total[t.mediaId]) }
    }

    fun current(now: Long = System.currentTimeMillis()): Map<Long, PaceState> = withOthers(Pace.all.value, recorded.value, now)

    val pace: Flow<Map<Long, PaceState>> = combine(Pace.all, recorded, Pace.now) { own, all, now -> withOthers(own, all, now) }

    val held: Flow<Set<Long>> = combine(pace, Pace.now) { all, now -> all.filterValues { it.locked(now) }.keys }.distinctUntilChanged()
}
