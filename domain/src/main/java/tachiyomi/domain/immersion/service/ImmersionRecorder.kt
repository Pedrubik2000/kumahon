package tachiyomi.domain.immersion.service

import tachiyomi.domain.immersion.model.RecordedImmersionEvent
import tachiyomi.domain.immersion.model.SessionId

fun interface ImmersionDeviceIdProvider {
    fun get(): String
}

fun interface ImmersionRepairScheduler {
    fun schedule(sessionId: SessionId, reason: ImmersionRepairReason)
}

fun interface ImmersionRollupScheduler {
    fun schedule(lastEventId: tachiyomi.domain.immersion.model.EventId, eventCount: Int)
}

fun interface ImmersionEventPersistenceObserver {
    fun onPersisted(events: List<RecordedImmersionEvent>)
}

enum class ImmersionRepairReason {
    SESSION_COUNTER_DIVERGENCE,
    EVENT_WRITE_FAILURE,
}
