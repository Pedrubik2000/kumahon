package mihon.feature.stats.capture

import android.app.Application
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.ui.stats.normalizeStatsReaderIdleTimeoutSeconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.feature.stats.rollup.ImmersionRollupJob
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.immersion.model.CharacterVolume
import tachiyomi.domain.immersion.model.EventId
import tachiyomi.domain.immersion.model.EventType
import tachiyomi.domain.immersion.model.ExposureEvent
import tachiyomi.domain.immersion.model.ImmersionSessionStart
import tachiyomi.domain.immersion.model.ImmersionSourceUnit
import tachiyomi.domain.immersion.model.ImmersionTitle
import tachiyomi.domain.immersion.model.ImmersionTitleIdentityAdapter
import tachiyomi.domain.immersion.model.LanguageTag
import tachiyomi.domain.immersion.model.MillisecondDuration
import tachiyomi.domain.immersion.model.NetCharacterProgress
import tachiyomi.domain.immersion.model.NonNegativeCounter
import tachiyomi.domain.immersion.model.PersistenceResult
import tachiyomi.domain.immersion.model.SessionEvent
import tachiyomi.domain.immersion.model.SessionId
import tachiyomi.domain.immersion.model.SessionStatus
import tachiyomi.domain.immersion.model.SourceKind
import tachiyomi.domain.immersion.model.SourceUnitId
import tachiyomi.domain.immersion.repository.ImmersionRecorderRepository
import tachiyomi.domain.immersion.service.ImmersionStatsPreferences
import tachiyomi.domain.immersion.service.ImmersionStatsVersions
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.ZoneId
import java.util.UUID

object ReadingRecorder {

    private sealed interface Command {
        data class Page(
            val mangaId: Long,
            val mangaTitle: String,
            val chapterId: Long,
            val pageIndex: Int,
            val text: String,
            val at: Long,
        ) : Command

        data class Pause(val at: Long) : Command
    }

    private class Open(
        val id: SessionId,
        val mangaId: Long,
        val startedAt: Long,
        val offset: Int,
        var lastAt: Long,
        var sequence: Long,
        var lastLocator: String? = null,
        val seen: MutableMap<String, Int> = mutableMapOf(),
    )

    private val commands = Channel<Command>(Channel.UNLIMITED)
    private var open: Open? = null

    fun page(mangaId: Long, mangaTitle: String, chapterId: Long, pageIndex: Int, text: String) {
        commands.trySend(
            Command.Page(mangaId, mangaTitle, chapterId, pageIndex, text, System.currentTimeMillis()),
        )
    }

    fun pause() {
        commands.trySend(Command.Pause(System.currentTimeMillis()))
    }

    private val repository: ImmersionRecorderRepository by lazy { Injekt.get() }

    private val idleMs: Long
        get() = normalizeStatsReaderIdleTimeoutSeconds(
            Injekt.get<ImmersionStatsPreferences>().readerIdleTimeoutSeconds().get(),
        ) * 1000L

    private suspend fun onPage(c: Command.Page) {
        val idle = idleMs
        val titleIdentity = ImmersionTitleIdentityAdapter.manga(c.mangaId, "")
        open?.let {
            if (it.mangaId != c.mangaId || isIdleGap(it.lastAt, c.at, idle)) {
                end(it, endTime(it.lastAt, c.at, idle))
            }
        }
        val titleId = titleIdentity.id
        var session = open
        var active = 0L
        if (session == null) {
            val zone = ZoneId.systemDefault()
            val offset = zone.rules.getOffset(java.time.Instant.ofEpochMilli(c.at)).totalSeconds
            val id = SessionId(UUID.randomUUID().toString())
            val title = ImmersionTitle(
                id = titleId,
                mediaKind = titleIdentity.mediaKind,
                sourceKey = titleIdentity.sourceKey,
                profileId = titleIdentity.profileId,
                languageTag = LanguageTag("ja"),
                displayTitle = c.mangaTitle.ifBlank { "Manga ${c.mangaId}" },
                libraryId = titleIdentity.libraryId,
                mediaId = titleIdentity.mediaId,
                createdAtEpochMillis = c.at,
                updatedAtEpochMillis = c.at,
            )
            val start = ImmersionSessionStart(
                id = id,
                deviceId = Injekt.get<SyncPreferences>().uniqueDeviceID(),
                titleId = titleId,
                mediaKind = title.mediaKind,
                languageTag = title.languageTag,
                profileId = title.profileId,
                startedAtEpochMillis = c.at,
                startZoneId = zone.id,
                startOffsetSeconds = offset,
                captureVersion = ImmersionStatsVersions.CAPTURE,
                schemaVersion = ImmersionStatsVersions.SCHEMA,
            )
            val startEvent = SessionEvent(
                id = EventId(UUID.randomUUID().toString()),
                sessionId = id,
                sequence = 1,
                occurredAtEpochMillis = c.at,
                timezoneOffsetSeconds = offset,
                type = EventType.SESSION_STARTED,
            )
            if (!repository.startSession(title, start, startEvent).ok()) return
            session = Open(id, c.mangaId, c.at, offset, c.at, 1).also { open = it }
        } else {
            active = activeMillis(session.lastAt, c.at, idle)
        }

        val locator = pageLocator(c.chapterId, c.pageIndex)
        if (isRepeat(session.lastLocator, locator)) return
        val (gross, unique) = pageCharacters(c.text)
        val replays = session.seen[locator]
        val sequence = session.sequence + 1
        val event = ExposureEvent(
            id = EventId(UUID.randomUUID().toString()),
            sessionId = session.id,
            sequence = sequence,
            occurredAtEpochMillis = c.at,
            timezoneOffsetSeconds = session.offset,
            source = ImmersionSourceUnit(
                id = SourceUnitId(pageUnitUuid(titleId.value, locator)),
                titleId = titleId,
                sourceKind = SourceKind.MANGA_PAGE,
                canonicalLocator = locator,
                normalizedTextHash = pageHash(locator),
                chapterOrSectionId = c.chapterId.toString(),
                pageOrCueIndex = c.pageIndex.toLong(),
                firstExposedAtEpochMillis = c.at,
                lastExposedAtEpochMillis = c.at,
                characterCounts = CharacterVolume(NonNegativeCounter(gross), NonNegativeCounter(unique)),
            ),
            activeDuration = MillisecondDuration(active),
            grossCharacters = NonNegativeCounter(gross),
            uniqueSourceCharacters = NonNegativeCounter(if (replays == null) unique else 0),
            netCharacters = NetCharacterProgress.ZERO,
            replayOrdinal = replays?.plus(1) ?: 0,
            exposurePolicy = PAGE_EXPOSURE_POLICY,
        )
        if (!repository.appendExposure(event).ok()) {
            open = null
            return
        }
        session.lastLocator = locator
        session.sequence = sequence
        session.lastAt = c.at
        session.seen[locator] = event.replayOrdinal
    }

    private suspend fun end(session: Open, at: Long) {
        open = null
        val endAt = maxOf(at, session.lastAt)
        val active = endAt - session.lastAt
        val paused = repository.appendEventBatch(
            listOf(
                SessionEvent(
                    id = EventId(UUID.randomUUID().toString()),
                    sessionId = session.id,
                    sequence = session.sequence + 1,
                    occurredAtEpochMillis = endAt,
                    timezoneOffsetSeconds = session.offset,
                    type = EventType.PAUSED,
                    activeDuration = MillisecondDuration(active),
                ),
            ),
        )
        if (paused.any { !it.ok() }) return
        repository.finalizeSession(
            session.id,
            SessionStatus.COMPLETED,
            endAt,
            MillisecondDuration(endAt - session.startedAt),
        )
        ImmersionRollupJob.start(Injekt.get<Application>())
    }

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                repository.recoverAbandonedSessions(System.currentTimeMillis() - idleMs)
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "Reading recorder could not recover sessions" }
            }
            for (command in commands) {
                try {
                    when (command) {
                        is Command.Page -> onPage(command)
                        is Command.Pause -> open?.let { end(it, endTime(it.lastAt, command.at, idleMs)) }
                    }
                } catch (e: Exception) {
                    open = null
                    logcat(LogPriority.WARN, e) { "Reading recorder dropped an event" }
                }
            }
        }
    }

    private fun PersistenceResult.ok() = this is PersistenceResult.Applied || this is PersistenceResult.AlreadyApplied
}
