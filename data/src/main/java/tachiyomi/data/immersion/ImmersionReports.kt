package tachiyomi.data.immersion

import tachiyomi.data.DatabaseHandler
import tachiyomi.data.Immersion_daily_rollup
import tachiyomi.domain.immersion.model.CharacterCoverage
import tachiyomi.domain.immersion.model.CharacterVolume
import tachiyomi.domain.immersion.model.ImmersionDailyRollup
import tachiyomi.domain.immersion.model.ImmersionLocalDate
import tachiyomi.domain.immersion.model.ImmersionOverview
import tachiyomi.domain.immersion.model.LanguageTag
import tachiyomi.domain.immersion.model.LocalDateRange
import tachiyomi.domain.immersion.model.MediaKind
import tachiyomi.domain.immersion.model.MillisecondDuration
import tachiyomi.domain.immersion.model.NetCharacterProgress
import tachiyomi.domain.immersion.model.NonNegativeCounter
import tachiyomi.domain.immersion.model.ProvenanceState
import tachiyomi.domain.immersion.model.ReadingMetrics
import tachiyomi.domain.immersion.model.StatsFilter
import tachiyomi.domain.immersion.model.TitleId

internal class ImmersionReports(private val handler: DatabaseHandler) {
    suspend fun overview(): ImmersionOverview =
        handler.await {
            val row = immersionQueries.selectImmersionOverview().executeAsOne()
            mapCorruption("immersion overview") {
                ImmersionOverview(
                    activeDuration = MillisecondDuration(row.active_duration_ms),
                    grossCharacters = NonNegativeCounter(row.gross_characters),
                    uniqueSourceCharacters = NonNegativeCounter(row.unique_source_characters),
                    netCharacters = NetCharacterProgress(row.net_characters),
                    sourceUnits = NonNegativeCounter(row.source_units),
                    cardsCreated = NonNegativeCounter(row.cards_created),
                    cardsUpdated = NonNegativeCounter(row.cards_updated),
                    sessions = NonNegativeCounter(row.sessions),
                )
            }
        }

    suspend fun availableDateRange(filter: StatsFilter): LocalDateRange? =
        handler.await {
            val args = filter.sqlArgs()
            val row = immersionQueries.selectImmersionAnalyticsDateBounds(
                filterMediaKinds = args.filterMediaKinds,
                mediaKinds = args.mediaKinds,
                filterProfileIds = args.filterProfileIds,
                profileIds = args.profileIds,
                filterLanguageTags = args.filterLanguageTags,
                languageTags = args.languageTags,
                filterTitleIds = args.filterTitleIds,
                titleIds = args.titleIds,
                includeLegacy = filter.includeLegacyAggregates.toLong(),
                filterProvenance = args.filterProvenance,
                provenanceStates = args.provenanceStates,
                includeRereads = filter.includeRereadsAndReplays.toLong(),
            ).executeAsOne()
            val start = row.first_date ?: return@await null
            val end = row.last_date ?: return@await null
            LocalDateRange(
                ImmersionLocalDate(start),
                ImmersionLocalDate(end),
            )
        }

    suspend fun dailyRollups(range: LocalDateRange): List<ImmersionDailyRollup> =
        handler.await {
            immersionQueries.selectImmersionDailyRollups(
                range.start.epochDay,
                range.endInclusive.epochDay,
            ).executeAsList().map(Immersion_daily_rollup::toDomain)
        }
}

private fun Immersion_daily_rollup.toDomain(): ImmersionDailyRollup =
    mapCorruption("daily rollup $scope_key") {
        ImmersionDailyRollup(
            date = ImmersionLocalDate(local_date),
            profileId = profile_id,
            languageTag = language_tag.takeIf(String::isNotBlank)?.let(::LanguageTag),
            mediaKind = MediaKind.valueOf(media_kind),
            titleId = TitleId(title_id),
            metrics = ReadingMetrics(
                activeTime = MillisecondDuration(active_duration_ms),
                characters = CharacterVolume(
                    gross = NonNegativeCounter(gross_characters),
                    uniqueSource = NonNegativeCounter(unique_source_characters),
                    netProgress = NetCharacterProgress(net_characters),
                ),
                distinctCharacters = NonNegativeCounter(distinct_characters),
                newCharacters = NonNegativeCounter(new_characters),
                sourceUnits = NonNegativeCounter(source_units),
                sessions = NonNegativeCounter(sessions),
                cardsCreated = NonNegativeCounter(cards_created),
                cardsUpdated = NonNegativeCounter(cards_updated),
                characterCoverage = CharacterCoverage(),
            ),
            provenanceState = ProvenanceState.valueOf(provenance_state),
            replay = replay_state == "REPLAY",
            rollupVersion = rollup_version.toIntExact("rollup version"),
        )
    }
