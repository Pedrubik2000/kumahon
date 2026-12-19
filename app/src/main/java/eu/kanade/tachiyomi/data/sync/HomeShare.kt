package eu.kanade.tachiyomi.data.sync

import android.app.Application
import chimahon.anilist.PaceState
import chimahon.srs.SyncTrigger
import eu.kanade.tachiyomi.ui.glass.GlassTitle
import eu.kanade.tachiyomi.ui.glass.GlassTitles
import eu.kanade.tachiyomi.ui.glass.ListFilter
import chimahon.settings.SharedHome
import eu.kanade.tachiyomi.data.coverage.SourceCoverage
import eu.kanade.tachiyomi.data.pace.Pace
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

object HomeShare {
    val value = MutableStateFlow<Any?>(null)

    @Volatile var me: () -> String = { "" }

    @Volatile private var titles: Pair<Set<Long>, Set<Long>>? = null

    fun mine(previous: Any?): SharedHome.Part {
        val before = SharedHome.mine(previous, me()) ?: SharedHome.Part()
        if (!Pace.loaded.isCompleted) return before
        val now = System.currentTimeMillis()
        val locks = Pace.all.value.filter { (key, state) -> key > 0 && state.locked(now) }.mapValues { it.value.lockUntil }
        val max = runCatching { Injekt.get<SourceCoverage>().freshMaxVolumes() }.getOrDefault(emptyMap())
        val (done, unread) = titles ?: (before.done to before.unread)
        return SharedHome.Part(locks, max, done, unread)
    }

    fun withOthers(own: Map<Long, PaceState>, shared: Any?, now: Long): Map<Long, PaceState> {
        val others = SharedHome.othersLocks(shared, me(), now)
        if (others.isEmpty()) return own
        return own + others.mapValues { (id, until) ->
            val s = own[id]
            if (s != null && s.locked(now) && s.lockUntil >= until) s else (s ?: PaceState()).copy(on = true, lockUntil = until)
        }
    }

    fun maxVolumes(own: Map<Long, Int>): Map<Long, Int> =
        SharedHome.othersMax(value.value, me()).let { others -> others + own.mapValues { (id, v) -> maxOf(v, others[id] ?: 0) } }

    fun withElsewhere(list: List<GlassTitle>): List<GlassTitle> {
        val reading = list.filter { ListFilter.READING.matches(it) && it.localMangaId != null && it.volumesHere > 0 }
        val own = reading.filter { GlassTitles.isCaughtUp(it) }.mapTo(HashSet()) { it.mediaId } to
            reading.filter { GlassTitles.hasUnreadHere(it) }.mapTo(HashSet()) { it.mediaId }
        val shared = value.value
        if (own != titles) {
            titles = own
            val sent = SharedHome.mine(shared, me())
            if (sent == null || sent.done != own.first || sent.unread != own.second) SyncTrigger.quick(Injekt.get<Application>(), "home titles changed")
        }
        val done = SharedHome.othersDone(shared, me())
        val unread = SharedHome.othersUnread(shared, me())
        if (done.isEmpty() && unread.isEmpty()) return list
        return list.map { t -> t.copy(doneElsewhere = t.mediaId in done, unreadElsewhere = t.mediaId in unread) }
    }

    val pace: Flow<Map<Long, PaceState>> = combine(Pace.all, value, Pace.now) { own, shared, now -> withOthers(own, shared, now) }
}
