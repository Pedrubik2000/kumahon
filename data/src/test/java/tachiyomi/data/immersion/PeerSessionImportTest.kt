package tachiyomi.data.immersion

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.Chapters
import tachiyomi.data.Database
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.History
import tachiyomi.data.MangaUpdateStrategyColumnAdapter
import tachiyomi.data.Mangas
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.Reading_sessions
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.domain.immersion.model.CharacterVolume
import tachiyomi.domain.immersion.model.EventId
import tachiyomi.domain.immersion.model.EventType
import tachiyomi.domain.immersion.model.ExposureEvent
import tachiyomi.domain.immersion.model.ImmersionLocalDate
import tachiyomi.domain.immersion.model.ImmersionSessionStart
import tachiyomi.domain.immersion.model.ImmersionSourceUnit
import tachiyomi.domain.immersion.model.ImmersionTitle
import tachiyomi.domain.immersion.model.ImmersionTitleIdentityAdapter
import tachiyomi.domain.immersion.model.LanguageTag
import tachiyomi.domain.immersion.model.LocalDateRange
import tachiyomi.domain.immersion.model.MillisecondDuration
import tachiyomi.domain.immersion.model.NetCharacterProgress
import tachiyomi.domain.immersion.model.NonNegativeCounter
import tachiyomi.domain.immersion.model.SessionEvent
import tachiyomi.domain.immersion.model.SessionId
import tachiyomi.domain.immersion.model.SessionStatus
import tachiyomi.domain.immersion.model.SourceKind
import tachiyomi.domain.immersion.model.SourceUnitId
import tachiyomi.domain.immersion.repository.PeerReadingSession
import tachiyomi.domain.immersion.service.ImmersionStatsVersions

@Execution(ExecutionMode.SAME_THREAD)
class PeerSessionImportTest {

    private val dispatcher = Dispatchers.IO.limitedParallelism(1)
    private lateinit var driver: JdbcSqliteDriver
    private lateinit var repository: SqlDelightImmersionRepository

    @BeforeEach
    fun setUp() {
        driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        Database.Schema.create(driver).value
        driver.execute(null, "PRAGMA foreign_keys = ON", 0).value
        val database = Database(
            driver = driver,
            historyAdapter = History.Adapter(last_readAdapter = DateColumnAdapter),
            mangasAdapter = Mangas.Adapter(
                genreAdapter = StringListColumnAdapter,
                update_strategyAdapter = MangaUpdateStrategyColumnAdapter,
                memoAdapter = MemoColumnAdapter,
            ),
            chaptersAdapter = Chapters.Adapter(memoAdapter = MemoColumnAdapter),
            reading_sessionsAdapter = Reading_sessions.Adapter(read_atAdapter = DateColumnAdapter),
        )
        repository = SqlDelightImmersionRepository(AndroidDatabaseHandler(database, driver, dispatcher, dispatcher))
    }

    @AfterEach
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `a peer session counts once in overview, sessions and rollups`() = runTest {
        repository.importPeerSession(title(), peer()) shouldBe true
        repository.importPeerSession(title(), peer()) shouldBe false

        val overview = repository.overview()
        overview.sessions shouldBe NonNegativeCounter(1)
        overview.activeDuration shouldBe MillisecondDuration(600_000)
        overview.grossCharacters shouldBe NonNegativeCounter(3_000)
        overview.sourceUnits shouldBe NonNegativeCounter(12)
        val session = repository.sessionsPage(null, 10).items.single()
        session.deviceId shouldBe "pc"
        session.status shouldBe SessionStatus.COMPLETED
        session.endedAtEpochMillis shouldBe START + 900_000

        repository.rebuildRollups(RANGE, ImmersionStatsVersions.ROLLUP, START + 1_000_000)
        val rollups = repository.dailyRollups(RANGE)
        rollups.sumOf { it.metrics.activeTime.value } shouldBe 600_000
        rollups.sumOf { it.metrics.characters.gross.value } shouldBe 3_000
        rollups.sumOf { it.metrics.sessions.value } shouldBe 1
        repository.validateInvariants(ImmersionStatsVersions.ROLLUP).isFullyHealthy shouldBe true
    }

    @Test
    fun `a longer version replaces the shorter one and a shorter one never comes back`() = runTest {
        repository.importPeerSession(title(), peer()) shouldBe true
        val longer = peer().copy(endedAt = START + 1_200_000, activeMs = 900_000, characters = 4_000, pages = 15)
        repository.importPeerSession(title(), longer) shouldBe true
        repository.importPeerSession(title(), peer()) shouldBe false
        repository.importPeerSession(title(), longer) shouldBe false

        val overview = repository.overview()
        overview.sessions shouldBe NonNegativeCounter(1)
        overview.activeDuration shouldBe MillisecondDuration(900_000)
        overview.grossCharacters shouldBe NonNegativeCounter(4_000)
        repository.rebuildRollups(RANGE, ImmersionStatsVersions.ROLLUP, START + 2_000_000)
        repository.dailyRollups(RANGE).sumOf { it.metrics.characters.gross.value } shouldBe 4_000
    }

    @Test
    fun `own sessions are the ones recorded here, never the imported ones`() = runTest {
        recordHere()
        repository.importPeerSession(title(), peer()) shouldBe true

        val own = repository.ownMangaSessions()
        own.map { it.startedAt } shouldContainExactly listOf(START - 3_600_000)
        own.single().let {
            it.endedAt shouldBe START - 3_000_000
            it.activeMs shouldBe 120_000
            it.characters shouldBe 250
            it.pages shouldBe 1
            it.title shouldBe "Yotsuba"
            it.libraryId shouldBe 7
            it.chapterId shouldBe "42"
        }
    }

    @Test
    fun `a peer session of a library title lands on that title`() = runTest {
        recordHere()
        val mangaTitle = ImmersionTitleIdentityAdapter.manga(7, "").let {
            ImmersionTitle(
                id = it.id,
                mediaKind = it.mediaKind,
                sourceKey = it.sourceKey,
                languageTag = LanguageTag("ja"),
                displayTitle = "PC name",
                libraryId = it.libraryId,
                mediaId = it.mediaId,
                createdAtEpochMillis = START,
                updatedAtEpochMillis = START,
            )
        }
        repository.importPeerSession(mangaTitle, peer()) shouldBe true
        repository.sessionsPage(null, 10).items.map { it.titleId }.distinct() shouldContainExactly listOf(mangaTitle.id)
        repository.ownMangaSessions().single().title shouldBe "Yotsuba"
    }

    private suspend fun recordHere() {
        val identity = ImmersionTitleIdentityAdapter.manga(7, "")
        val at = START - 3_600_000
        val id = SessionId("00000000-0000-0000-0000-000000000007")
        val title = ImmersionTitle(
            id = identity.id,
            mediaKind = identity.mediaKind,
            sourceKey = identity.sourceKey,
            languageTag = LanguageTag("ja"),
            displayTitle = "Yotsuba",
            libraryId = identity.libraryId,
            mediaId = identity.mediaId,
            createdAtEpochMillis = at,
            updatedAtEpochMillis = at,
        )
        repository.startSession(
            title,
            ImmersionSessionStart(
                id = id,
                deviceId = "tablet-uuid",
                titleId = title.id,
                mediaKind = title.mediaKind,
                languageTag = title.languageTag,
                startedAtEpochMillis = at,
                startZoneId = "UTC",
                startOffsetSeconds = 0,
                captureVersion = ImmersionStatsVersions.CAPTURE,
                schemaVersion = ImmersionStatsVersions.SCHEMA,
            ),
            SessionEvent(EventId("00000000-0000-0000-0001-000000000001"), id, 1, at, 0, EventType.SESSION_STARTED),
        )
        repository.appendExposure(
            ExposureEvent(
                id = EventId("00000000-0000-0000-0001-000000000002"),
                sessionId = id,
                sequence = 2,
                occurredAtEpochMillis = at + 120_000,
                timezoneOffsetSeconds = 0,
                source = ImmersionSourceUnit(
                    id = SourceUnitId("00000000-0000-0000-0002-000000000001"),
                    titleId = title.id,
                    sourceKind = SourceKind.MANGA_PAGE,
                    canonicalLocator = "42:0",
                    normalizedTextHash = "h",
                    chapterOrSectionId = "42",
                    pageOrCueIndex = 0,
                    firstExposedAtEpochMillis = at,
                    lastExposedAtEpochMillis = at + 120_000,
                    characterCounts = CharacterVolume(NonNegativeCounter(250), NonNegativeCounter(250)),
                ),
                activeDuration = MillisecondDuration(120_000),
                grossCharacters = NonNegativeCounter(250),
                uniqueSourceCharacters = NonNegativeCounter(250),
                netCharacters = NetCharacterProgress.ZERO,
                exposurePolicy = "reader-page-v1",
            ),
        )
        repository.finalizeSession(id, SessionStatus.COMPLETED, START - 3_000_000, MillisecondDuration(600_000))
    }

    private fun title() = ImmersionTitle(
        id = tachiyomi.domain.immersion.model.TitleId("00000000-0000-0000-0003-000000000001"),
        mediaKind = tachiyomi.domain.immersion.model.MediaKind.MANGA,
        sourceKey = "peer:yotsuba",
        languageTag = LanguageTag("ja"),
        displayTitle = "Yotsuba",
        createdAtEpochMillis = START,
        updatedAtEpochMillis = START,
    )

    private fun peer() = PeerReadingSession(
        key = "pc:$START",
        device = "pc",
        startedAt = START,
        endedAt = START + 900_000,
        activeMs = 600_000,
        characters = 3_000,
        pages = 12,
        volume = "第03巻",
    )

    private companion object {
        const val START = 1_765_000_000_000L
        val RANGE = LocalDateRange(ImmersionLocalDate(20_400), ImmersionLocalDate(20_440))
    }
}
