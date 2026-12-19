package eu.kanade.tachiyomi.data.sync

import chimahon.anilist.PaceState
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

    fun mine(previous: Any?): SharedHome.Part {
        if (!Pace.loaded.isCompleted) return SharedHome.mine(previous, me()) ?: SharedHome.Part()
        val now = System.currentTimeMillis()
        val locks = Pace.all.value.filter { (key, state) -> key > 0 && state.locked(now) }.mapValues { it.value.lockUntil }
        val max = runCatching { Injekt.get<SourceCoverage>().freshMaxVolumes() }.getOrDefault(emptyMap())
        return SharedHome.Part(locks, max)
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

    val pace: Flow<Map<Long, PaceState>> = combine(Pace.all, value, Pace.now) { own, shared, now -> withOthers(own, shared, now) }
}
