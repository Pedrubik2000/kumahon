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
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

object HomeShare {
    val recorded = MutableStateFlow<Map<String, String>>(emptyMap())

    @Volatile var me: () -> String = { "" }

    @Volatile private var titles: Pair<Set<Long>, Set<Long>>? = null

    private fun myKey() = SharedHome.key(me())

    private fun others(all: Map<String, String> = recorded.value) =
        all.filterKeys { it != myKey() }.values.mapNotNull(SharedHome::decode)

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
        val locks = Pace.all.value.filter { (key, state) -> key > 0 && state.locked(now) }.mapValues { it.value.lockUntil }
        val max = runCatching { Injekt.get<SourceCoverage>().freshMaxVolumes() }.getOrDefault(emptyMap())
        val (done, unread) = titles ?: (before.done to before.unread)
        return SharedHome.Part(locks, max, done, unread)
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
        val own = reading.filter { GlassTitles.isCaughtUp(it) }.mapTo(HashSet()) { it.mediaId } to
            reading.filter { GlassTitles.hasUnreadHere(it) }.mapTo(HashSet()) { it.mediaId }
        if (own != titles) {
            titles = own
            val sent = SharedHome.decode(recorded.value[myKey()])
            if (sent == null || sent.done != own.first || sent.unread != own.second) SyncTrigger.quick(Injekt.get<Application>(), "home titles changed")
        }
        val parts = others()
        val done = SharedHome.done(parts)
        val unread = SharedHome.unread(parts)
        if (done.isEmpty() && unread.isEmpty()) return list
        return list.map { t -> t.copy(doneElsewhere = t.mediaId in done, unreadElsewhere = t.mediaId in unread) }
    }

    val pace: Flow<Map<Long, PaceState>> = combine(Pace.all, recorded, Pace.now) { own, all, now -> withOthers(own, all, now) }
}
