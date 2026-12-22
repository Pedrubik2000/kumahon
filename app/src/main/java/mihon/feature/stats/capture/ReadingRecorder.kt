package mihon.feature.stats.capture

import android.app.Application
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.ui.glass.title.StatsHome
import eu.kanade.tachiyomi.ui.glass.title.statsHome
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
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

object ReadingRecorder {

    private sealed interface Command {
        data class Page(val page: Viewed) : Command

        data class Pause(val at: Long) : Command
    }

    private class Viewed(
        val mangaId: Long,
        val mangaTitle: String,
        val chapterId: Long,
        val pageIndex: Int,
        val text: suspend () -> String,
        val since: Long,
    ) {
        val locator = pageLocator(chapterId, pageIndex)
    }

    private class Open(
        val id: SessionId,
        val mangaId: Long,
        val startedAt: Long,
        val offset: Int,
        var lastAt: Long,
        var sequence: Long,
        val seen: MutableMap<String, Int> = mutableMapOf(),
    )

    private val commands = Channel<Command>(Channel.UNLIMITED)
    private var open: Open? = null
    private var viewed: Viewed? = null

    fun page(mangaId: Long, mangaTitle: String, chapterId: Long, pageIndex: Int, text: suspend () -> String) {
        commands.trySend(
            Command.Page(Viewed(mangaId, mangaTitle, chapterId, pageIndex, text, System.currentTimeMillis())),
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

    private val homes = HashMap<Long, StatsHome>()

    private suspend fun atHome(page: Viewed): Viewed {
        val home = homes.getOrPut(page.mangaId) { statsHome(page.mangaId, page.mangaTitle) }
        if (home.mangaId == page.mangaId) return page
        return Viewed(home.mangaId, home.title, page.chapterId, page.pageIndex, page.text, page.since)
    }

    private suspend fun onPage(next: Viewed) {
        val current = viewed
        if (current != null && isRepeat(current.locator, next.locator)) return
        current?.let { leave(it, next.since) }
        viewed = next
    }

    private suspend fun onPause(at: Long) {
        viewed?.let { leave(it, at) }
        viewed = null
        open?.let { end(it) }
    }

    private suspend fun leave(page: Viewed, leftAt: Long) {
        val idle = idleMs
        val active = activeMillis(page.since, leftAt, idle)
        val gap = isIdleGap(page.since, leftAt, idle)
        open?.let { if (it.mangaId != page.mangaId) end(it) }
        if (!keepsPage(open != null, active)) return
        val session = open ?: start(page) ?: return
        val text = page.text()
        val (gross, unique) = pageCharacters(text)
        val replays = session.seen[page.locator]
        val at = page.since + active
        val titleId = ImmersionTitleIdentityAdapter.manga(page.mangaId, "").id
        val event = ExposureEvent(
            id = EventId(UUID.randomUUID().toString()),
            sessionId = session.id,
            sequence = session.sequence + 1,
            occurredAtEpochMillis = at,
            timezoneOffsetSeconds = session.offset,
            source = ImmersionSourceUnit(
                id = SourceUnitId(pageUnitUuid(titleId.value, page.locator)),
                titleId = titleId,
                sourceKind = SourceKind.MANGA_PAGE,
                canonicalLocator = page.locator,
                normalizedTextHash = pageHash(page.locator),
                chapterOrSectionId = page.chapterId.toString(),
                pageOrCueIndex = page.pageIndex.toLong(),
                firstExposedAtEpochMillis = page.since,
                lastExposedAtEpochMillis = at,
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
            end(session)
            return
        }
        session.sequence = event.sequence
        session.lastAt = at
        session.seen[page.locator] = event.replayOrdinal
        if (gap) end(session)
    }

    private suspend fun start(page: Viewed): Open? {
        val zone = ZoneId.systemDefault()
        val offset = zone.rules.getOffset(Instant.ofEpochMilli(page.since)).totalSeconds
        val titleIdentity = ImmersionTitleIdentityAdapter.manga(page.mangaId, "")
        val id = SessionId(UUID.randomUUID().toString())
        val title = ImmersionTitle(
            id = titleIdentity.id,
            mediaKind = titleIdentity.mediaKind,
            sourceKey = titleIdentity.sourceKey,
            profileId = titleIdentity.profileId,
            languageTag = LanguageTag("ja"),
            displayTitle = page.mangaTitle.ifBlank { "Manga ${page.mangaId}" },
            libraryId = titleIdentity.libraryId,
            mediaId = titleIdentity.mediaId,
            createdAtEpochMillis = page.since,
            updatedAtEpochMillis = page.since,
        )
        val start = ImmersionSessionStart(
            id = id,
            deviceId = Injekt.get<SyncPreferences>().uniqueDeviceID(),
            titleId = title.id,
            mediaKind = title.mediaKind,
            languageTag = title.languageTag,
            profileId = title.profileId,
            startedAtEpochMillis = page.since,
            startZoneId = zone.id,
            startOffsetSeconds = offset,
            captureVersion = ImmersionStatsVersions.CAPTURE,
            schemaVersion = ImmersionStatsVersions.SCHEMA,
        )
        val startEvent = SessionEvent(
            id = EventId(UUID.randomUUID().toString()),
            sessionId = id,
            sequence = 1,
            occurredAtEpochMillis = page.since,
            timezoneOffsetSeconds = offset,
            type = EventType.SESSION_STARTED,
        )
        if (!repository.startSession(title, start, startEvent).ok()) return null
        return Open(id, page.mangaId, page.since, offset, page.since, 1).also { open = it }
    }

    private suspend fun end(session: Open) {
        open = null
        repository.finalizeSession(
            session.id,
            SessionStatus.COMPLETED,
            session.lastAt,
            MillisecondDuration(session.lastAt - session.startedAt),
        )
        ImmersionRollupJob.start(Injekt.get<Application>())
    }

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            repository.recoverAbandonedSessions(System.currentTimeMillis() - idleMs)
            for (command in commands) {
                try {
                    when (command) {
                        is Command.Page -> onPage(atHome(command.page))
                        is Command.Pause -> onPause(command.at)
                    }
                } catch (e: Exception) {
                    open?.let { runCatching { end(it) } }
                    open = null
                    viewed = null
                    logcat(LogPriority.WARN, e) { "Reading recorder dropped an event" }
                }
            }
        }
    }

    private fun PersistenceResult.ok() = this is PersistenceResult.Applied || this is PersistenceResult.AlreadyApplied
}
