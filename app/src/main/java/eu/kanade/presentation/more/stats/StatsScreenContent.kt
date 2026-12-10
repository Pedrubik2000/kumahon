package eu.kanade.presentation.more.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.icerock.moko.resources.PluralsResource
import eu.kanade.tachiyomi.ui.stats.SOURCE_UNITS_GOAL_METRIC
import eu.kanade.tachiyomi.ui.stats.StatsGoalDisplayKind
import eu.kanade.tachiyomi.ui.stats.StatsTitleLinkState
import eu.kanade.tachiyomi.ui.stats.durationMillis
import eu.kanade.tachiyomi.ui.stats.sessionRelinkTargets
import eu.kanade.tachiyomi.ui.stats.statsDurationParts
import eu.kanade.tachiyomi.ui.stats.statsGoalDisplayValue
import eu.kanade.tachiyomi.ui.stats.titleMutationBlockerLabel
import tachiyomi.domain.immersion.model.AnalyticsActivityTotals
import tachiyomi.domain.immersion.model.AnalyticsAnkiCapabilityReason
import tachiyomi.domain.immersion.model.AnalyticsAnkiReport
import tachiyomi.domain.immersion.model.AnalyticsCharacterPriorityMode
import tachiyomi.domain.immersion.model.AnalyticsCharacterRange
import tachiyomi.domain.immersion.model.AnalyticsCharacterRow
import tachiyomi.domain.immersion.model.AnalyticsCharacterScript
import tachiyomi.domain.immersion.model.AnalyticsEstimateConfidence
import tachiyomi.domain.immersion.model.AnalyticsEstimateUnit
import tachiyomi.domain.immersion.model.AnalyticsSort
import tachiyomi.domain.immersion.model.AnalyticsTitleCoverageFilter
import tachiyomi.domain.immersion.model.AnalyticsTitleEstimate
import tachiyomi.domain.immersion.model.AnalyticsTitleRow
import tachiyomi.domain.immersion.model.AnalyticsTitleSeriesSelection
import tachiyomi.domain.immersion.model.AnalyticsTitleSort
import tachiyomi.domain.immersion.model.AnalyticsTitleStateFilter
import tachiyomi.domain.immersion.model.AnalyticsTrendPoint
import tachiyomi.domain.immersion.model.CapabilityState
import tachiyomi.domain.immersion.model.CharacterMetric
import tachiyomi.domain.immersion.model.ImmersionLocalDate
import tachiyomi.domain.immersion.model.ImmersionSession
import tachiyomi.domain.immersion.model.ImmersionTitleMutationPreview
import tachiyomi.domain.immersion.model.MaturityTier
import tachiyomi.domain.immersion.model.MediaKind
import tachiyomi.domain.immersion.model.ProvenanceState
import tachiyomi.domain.immersion.model.ReadingMetrics
import tachiyomi.domain.immersion.model.SessionStatus
import tachiyomi.domain.immersion.model.SourceKind
import tachiyomi.domain.immersion.model.TitleId
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun titleLinkStatus(state: StatsTitleLinkState?): String = when (state) {
    StatsTitleLinkState.AVAILABLE -> stringResource(KMR.strings.stats_title_link_available)
    StatsTitleLinkState.LEGACY_ONLY -> stringResource(KMR.strings.stats_title_link_legacy_only)
    StatsTitleLinkState.UNAVAILABLE, null ->
        stringResource(KMR.strings.stats_title_link_unavailable)
}

@Composable
internal fun titleLinkExplanation(state: StatsTitleLinkState?): String? = when (state) {
    StatsTitleLinkState.AVAILABLE -> null
    StatsTitleLinkState.LEGACY_ONLY -> stringResource(KMR.strings.stats_title_link_legacy_only_detail)
    StatsTitleLinkState.UNAVAILABLE, null ->
        stringResource(KMR.strings.stats_title_link_unavailable_detail)
}

@Composable
internal fun estimateRemainingAmount(
    mediaKind: MediaKind,
    estimate: AnalyticsTitleEstimate,
): String {
    val quantity = estimate.remainingAmount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    return when (estimate.unit) {
        AnalyticsEstimateUnit.CHARACTERS -> pluralStringResource(
            KMR.plurals.stats_character_count,
            quantity,
            formatCount(estimate.remainingAmount),
        )
        AnalyticsEstimateUnit.MEDIA_UNITS -> titleUnitCount(mediaKind, estimate.remainingAmount)
    }
}

@Composable
internal fun titleStateLabel(completed: Boolean?): String = when (completed) {
    true -> stringResource(KMR.strings.stats_title_completed)
    false -> stringResource(KMR.strings.stats_title_in_progress)
    null -> stringResource(KMR.strings.stats_title_state_unknown)
}

@Composable
internal fun titleUnitCount(
    mediaKind: MediaKind,
    count: Long,
): String {
    val quantity = count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    val formatted = formatCount(count)
    return when (mediaKind) {
        MediaKind.NOVEL -> pluralStringResource(KMR.plurals.stats_section_count, quantity, formatted)
        MediaKind.MANGA -> pluralStringResource(KMR.plurals.stats_chapter_count, quantity, formatted)
        MediaKind.VIDEO -> pluralStringResource(KMR.plurals.stats_episode_count, quantity, formatted)
    }
}

@Composable
internal fun estimateConfidenceLabel(confidence: AnalyticsEstimateConfidence): String =
    when (confidence) {
        AnalyticsEstimateConfidence.LOW -> stringResource(KMR.strings.stats_confidence_low)
        AnalyticsEstimateConfidence.MEDIUM -> stringResource(KMR.strings.stats_confidence_medium)
        AnalyticsEstimateConfidence.HIGH -> stringResource(KMR.strings.stats_confidence_high)
    }

internal fun StatsScreenState.Success.sessionTitleName(session: ImmersionSession): String? =
    titleMetadata[session.titleId]?.localDisplayTitle
        ?: titleOptions.firstOrNull { it.titleId == session.titleId }?.displayTitle

@Composable
internal fun SessionTitleCorrectionDialog(
    session: ImmersionSession,
    titleOptions: List<AnalyticsTitleRow>,
    preview: StatsLoadable<ImmersionTitleMutationPreview>,
    onDismiss: () -> Unit,
    onPreview: (TitleId) -> Unit,
    onApply: () -> Unit,
    onClearPreview: () -> Unit,
) {
    var query by remember(session.id) { mutableStateOf("") }
    var target by remember(session.id) { mutableStateOf<AnalyticsTitleRow?>(null) }
    val targets = remember(session, titleOptions, query) {
        sessionRelinkTargets(session, titleOptions, query, SESSION_RELINK_TARGET_LIMIT)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(KMR.strings.stats_session_correct_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(KMR.strings.stats_session_correct_title_summary))
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        target = null
                        onClearPreview()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    label = { Text(stringResource(KMR.strings.stats_title_choose_target)) },
                )
                if (target == null) {
                    targets.forEach { option ->
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                target = option
                                query = option.displayTitle
                                onClearPreview()
                            },
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    option.displayTitle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    option.sourceKey,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                when {
                    preview.value != null -> SessionRelinkPreview(preview.value)
                    preview.error -> Text(
                        stringResource(KMR.strings.stats_title_mutation_failed),
                        color = MaterialTheme.colorScheme.error,
                    )
                    preview.refreshing -> Text(stringResource(KMR.strings.stats_loading_section))
                }
            }
        },
        confirmButton = {
            val exactPreview = preview.value
            Button(
                enabled = !preview.refreshing &&
                    if (exactPreview == null) target != null else exactPreview.canApply,
                onClick = {
                    if (exactPreview == null) {
                        target?.let { onPreview(it.titleId) }
                    } else {
                        onApply()
                    }
                },
            ) {
                Text(
                    stringResource(
                        if (exactPreview == null) {
                            KMR.strings.stats_title_preview_change
                        } else {
                            KMR.strings.stats_title_apply_change
                        },
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(KMR.strings.stats_close))
            }
        },
    )
}

@Composable
internal fun GoalCheckInDialog(
    onDismiss: () -> Unit,
    onConfirm: (String?) -> Unit,
) {
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(KMR.strings.stats_goal_check_in)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(MAX_GOAL_CHECK_IN_NOTE_LENGTH) },
                    label = { Text(stringResource(KMR.strings.stats_goal_check_in_note)) },
                    supportingText = {
                        Text(
                            stringResource(
                                KMR.strings.stats_goal_check_in_note_count,
                                note.length,
                                MAX_GOAL_CHECK_IN_NOTE_LENGTH,
                            ),
                        )
                    },
                    minLines = 2,
                    maxLines = 4,
                )
                NoteText(stringResource(KMR.strings.stats_goal_check_in_privacy))
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(note.trim().takeIf(String::isNotEmpty)) }) {
                Text(stringResource(KMR.strings.stats_goal_check_in))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(KMR.strings.stats_close))
            }
        },
    )
}

@Composable
private fun NoticeCard(lines: List<String>) {
    if (lines.isEmpty()) return
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                lines.forEach { line ->
                    Text(
                        text = line,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun NoteText(text: String, attached: Boolean = false) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = if (attached) Modifier.padding(start = 16.dp) else Modifier,
    )
}

@Composable
internal fun characterMetricLabel(value: CharacterMetric): String = when (value) {
    CharacterMetric.GROSS -> stringResource(KMR.strings.stats_basis_gross)
    CharacterMetric.UNIQUE_SOURCE -> stringResource(KMR.strings.stats_basis_unique)
    CharacterMetric.NET_PROGRESS -> stringResource(KMR.strings.stats_basis_net)
}

@Composable
internal fun tabLabel(value: StatsTab): String = when (value) {
    StatsTab.OVERVIEW -> stringResource(KMR.strings.stats_tab_overview)
    StatsTab.ACTIVITY -> stringResource(KMR.strings.stats_tab_activity)
    StatsTab.TITLES -> stringResource(KMR.strings.stats_tab_titles)
    StatsTab.CHARACTERS -> stringResource(KMR.strings.stats_tab_characters)
    StatsTab.SESSIONS -> stringResource(KMR.strings.stats_tab_sessions)
    StatsTab.GOALS -> stringResource(KMR.strings.stats_tab_goals)
    StatsTab.ANKI -> stringResource(KMR.strings.stats_tab_anki)
}

@Composable
internal fun sortLabel(value: AnalyticsSort): String = when (value) {
    AnalyticsSort.MOST_RECENT -> stringResource(KMR.strings.stats_sort_recent)
    AnalyticsSort.MOST_TIME -> stringResource(KMR.strings.stats_sort_time)
    AnalyticsSort.MOST_CHARACTERS -> stringResource(KMR.strings.stats_sort_characters)
    AnalyticsSort.MOST_OCCURRENCES -> stringResource(KMR.strings.stats_sort_occurrences)
    AnalyticsSort.FIRST_SEEN -> stringResource(KMR.strings.stats_sort_first_seen)
    AnalyticsSort.ALPHABETICAL -> stringResource(KMR.strings.stats_sort_alphabetical)
    AnalyticsSort.FREQUENCY_RANK -> stringResource(KMR.strings.stats_sort_frequency)
    AnalyticsSort.PRIORITY -> stringResource(KMR.strings.stats_sort_priority)
}

@Composable
internal fun characterScriptLabel(value: AnalyticsCharacterScript): String = when (value) {
    AnalyticsCharacterScript.HAN -> stringResource(KMR.strings.stats_character_script_han)
    AnalyticsCharacterScript.HIRAGANA ->
        stringResource(KMR.strings.stats_character_script_hiragana)
    AnalyticsCharacterScript.KATAKANA ->
        stringResource(KMR.strings.stats_character_script_katakana)
    AnalyticsCharacterScript.HANGUL -> stringResource(KMR.strings.stats_character_script_hangul)
    AnalyticsCharacterScript.LATIN -> stringResource(KMR.strings.stats_character_script_latin)
    AnalyticsCharacterScript.OTHER -> stringResource(KMR.strings.stats_character_script_other)
}

@Composable
internal fun unicodeScriptLabel(rawScript: String): String {
    val known = AnalyticsCharacterScript.entries.firstOrNull { it.name == rawScript }
    if (known != null && known != AnalyticsCharacterScript.OTHER) {
        return characterScriptLabel(known)
    }
    return rawScript.split('_').joinToString(" ") { word ->
        word.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
    }
}

@Composable
internal fun characterRangeLabel(value: AnalyticsCharacterRange): String = when (value) {
    AnalyticsCharacterRange.ENCOUNTERED ->
        stringResource(KMR.strings.stats_character_range_encountered)
    AnalyticsCharacterRange.FIRST_SEEN_IN_RANGE ->
        stringResource(KMR.strings.stats_character_range_new_in_range)
    AnalyticsCharacterRange.UNKNOWN ->
        stringResource(KMR.strings.stats_character_range_unknown)
    AnalyticsCharacterRange.NEW -> stringResource(KMR.strings.stats_character_range_new)
    AnalyticsCharacterRange.LEARNING ->
        stringResource(KMR.strings.stats_character_range_learning)
    AnalyticsCharacterRange.YOUNG -> stringResource(KMR.strings.stats_character_range_young)
    AnalyticsCharacterRange.MATURE -> stringResource(KMR.strings.stats_character_range_mature)
    AnalyticsCharacterRange.MISSING_HIGH_FREQUENCY ->
        stringResource(KMR.strings.stats_character_range_missing)
}

@Composable
internal fun characterPriorityModeLabel(value: AnalyticsCharacterPriorityMode): String =
    when (value) {
        AnalyticsCharacterPriorityMode.FREQUENCY ->
            stringResource(KMR.strings.stats_character_priority_frequency)
        AnalyticsCharacterPriorityMode.JLPT ->
            stringResource(KMR.strings.stats_character_priority_jlpt)
        AnalyticsCharacterPriorityMode.GRADE ->
            stringResource(KMR.strings.stats_character_priority_grade)
        AnalyticsCharacterPriorityMode.MIXED ->
            stringResource(KMR.strings.stats_character_priority_mixed)
    }

@Composable
internal fun characterGridModeLabel(value: StatsCharacterGridMode): String = when (value) {
    StatsCharacterGridMode.FREQUENCY ->
        stringResource(KMR.strings.stats_character_mode_frequency)
    StatsCharacterGridMode.FIRST_SEEN ->
        stringResource(KMR.strings.stats_character_mode_first_seen)
    StatsCharacterGridMode.MATURITY ->
        stringResource(KMR.strings.stats_character_mode_maturity)
    StatsCharacterGridMode.METADATA ->
        stringResource(KMR.strings.stats_character_mode_metadata)
    StatsCharacterGridMode.PRIORITY ->
        stringResource(KMR.strings.stats_character_mode_priority)
}

@Composable
internal fun characterMetadataBand(character: AnalyticsCharacterRow): String {
    val frequency = character.frequencyRank?.let(::formatCount)
        ?: stringResource(KMR.strings.stats_unavailable)
    val jlpt = character.jlptLevel?.let { "N$it" }
        ?: stringResource(KMR.strings.stats_unavailable)
    val grade = character.gradeLevel?.let { formatCount(it.toLong()) }
        ?: stringResource(KMR.strings.stats_unavailable)
    return if (
        character.frequencyRank == null &&
        character.jlptLevel == null &&
        character.gradeLevel == null
    ) {
        stringResource(KMR.strings.stats_character_metadata_unavailable)
    } else {
        stringResource(KMR.strings.stats_character_metadata_band, frequency, jlpt, grade)
    }
}

@Composable
internal fun titleSortLabel(value: AnalyticsTitleSort): String = when (value) {
    AnalyticsTitleSort.MOST_RECENT -> stringResource(KMR.strings.stats_sort_recent)
    AnalyticsTitleSort.ALPHABETICAL -> stringResource(KMR.strings.stats_sort_alphabetical)
    AnalyticsTitleSort.MOST_TIME -> stringResource(KMR.strings.stats_sort_time)
    AnalyticsTitleSort.MOST_CHARACTERS -> stringResource(KMR.strings.stats_sort_characters)
    AnalyticsTitleSort.READING_SPEED -> stringResource(KMR.strings.stats_sort_speed)
    AnalyticsTitleSort.MINING_RATE -> stringResource(KMR.strings.stats_sort_mining)
    AnalyticsTitleSort.PROGRESS -> stringResource(KMR.strings.stats_sort_progress)
}

@Composable
internal fun titleStateFilterLabel(value: AnalyticsTitleStateFilter): String = when (value) {
    AnalyticsTitleStateFilter.ALL -> stringResource(KMR.strings.stats_filter_all)
    AnalyticsTitleStateFilter.COMPLETED -> stringResource(KMR.strings.stats_title_completed)
    AnalyticsTitleStateFilter.IN_PROGRESS -> stringResource(KMR.strings.stats_title_in_progress)
    AnalyticsTitleStateFilter.UNKNOWN -> stringResource(KMR.strings.stats_title_state_unknown)
}

@Composable
internal fun titleCoverageFilterLabel(value: AnalyticsTitleCoverageFilter): String = when (value) {
    AnalyticsTitleCoverageFilter.ALL -> stringResource(KMR.strings.stats_filter_all)
    AnalyticsTitleCoverageFilter.COMPLETE ->
        stringResource(KMR.strings.stats_title_coverage_complete)
    AnalyticsTitleCoverageFilter.PARTIAL ->
        stringResource(KMR.strings.stats_title_coverage_partial)
    AnalyticsTitleCoverageFilter.MISSING ->
        stringResource(KMR.strings.stats_title_coverage_missing)
}

@Composable
internal fun goalMetricLabel(value: String): String = when (value) {
    "active_time_ms" -> stringResource(KMR.strings.stats_active_time)
    "gross_characters" -> stringResource(KMR.strings.stats_basis_gross)
    "unique_source_characters" -> stringResource(KMR.strings.stats_basis_unique)
    "net_characters" -> stringResource(KMR.strings.stats_basis_net)
    SOURCE_UNITS_GOAL_METRIC -> stringResource(KMR.strings.stats_source_units)
    "sessions" -> stringResource(KMR.strings.stats_sessions)
    "cards" -> stringResource(KMR.strings.stats_cards_created)
    "new_characters" -> stringResource(KMR.strings.stats_new_characters)
    "manual" -> stringResource(KMR.strings.stats_goal_manual)
    else -> stringResource(KMR.strings.stats_unknown)
}

@Composable
internal fun goalMultiplierLabel(value: Double): String =
    if (value == 0.0) {
        stringResource(KMR.strings.stats_goal_rest)
    } else {
        stringResource(KMR.strings.stats_percent, (value * 100).roundToInt())
    }

@Composable
internal fun goalTypeLabel(value: String): String = when (value) {
    "PERPETUAL_DAILY" -> stringResource(KMR.strings.stats_goal_type_daily)
    "DATE_BOUND_TOTAL" -> stringResource(KMR.strings.stats_goal_type_total)
    "FINISH_TITLE_BY_DATE" -> stringResource(KMR.strings.stats_goal_type_finish_title)
    "TOTAL" -> stringResource(KMR.strings.stats_goal_type_lifetime)
    "MANUAL" -> stringResource(KMR.strings.stats_goal_manual)
    else -> stringResource(KMR.strings.stats_goal_type_generic)
}

@Composable
internal fun formatGoalValue(metric: String, value: Double): String {
    val displayValue = statsGoalDisplayValue(metric, value)
    return when (displayValue.kind) {
        StatsGoalDisplayKind.DURATION -> formatDuration(displayValue.durationMillis())
        StatsGoalDisplayKind.COUNT -> formatDecimal(displayValue.value)
    }
}

@Composable
internal fun capabilityLabel(value: CapabilityState): String = when (value) {
    CapabilityState.AVAILABLE -> stringResource(KMR.strings.stats_available)
    CapabilityState.PARTIAL -> stringResource(KMR.strings.stats_partial)
    CapabilityState.UNAVAILABLE -> stringResource(KMR.strings.stats_unavailable)
    CapabilityState.STALE -> stringResource(KMR.strings.stats_stale)
}

@Composable
internal fun ankiReportLabel(value: AnalyticsAnkiReport): String = when (value) {
    AnalyticsAnkiReport.INVENTORY -> stringResource(KMR.strings.stats_anki_report_inventory)
    AnalyticsAnkiReport.CARD_ACTIVITY -> stringResource(KMR.strings.stats_anki_report_card_activity)
    AnalyticsAnkiReport.SOURCE_ATTRIBUTION ->
        stringResource(KMR.strings.stats_anki_report_source_attribution)
    AnalyticsAnkiReport.READING_TO_CARD_LAG ->
        stringResource(KMR.strings.stats_anki_report_reading_card_lag)
    AnalyticsAnkiReport.CARD_TO_MATURITY_LAG ->
        stringResource(KMR.strings.stats_anki_report_card_maturity_lag)
    AnalyticsAnkiReport.WEEKLY_FLOW -> stringResource(KMR.strings.stats_anki_report_weekly_flow)
    AnalyticsAnkiReport.REVIEW_HISTORY ->
        stringResource(KMR.strings.stats_anki_report_review_history)
    AnalyticsAnkiReport.RETENTION -> stringResource(KMR.strings.stats_anki_report_retention)
    AnalyticsAnkiReport.REVIEW_TIME -> stringResource(KMR.strings.stats_anki_report_review_time)
}

@Composable
internal fun ankiCapabilityReason(value: AnalyticsAnkiCapabilityReason): String? = when (value) {
    AnalyticsAnkiCapabilityReason.AVAILABLE -> null
    AnalyticsAnkiCapabilityReason.NO_CURRENT_INVENTORY ->
        stringResource(KMR.strings.stats_anki_capability_no_inventory)
    AnalyticsAnkiCapabilityReason.STALE_INVENTORY ->
        stringResource(KMR.strings.stats_anki_capability_stale)
    AnalyticsAnkiCapabilityReason.PARTIAL_INVENTORY ->
        stringResource(KMR.strings.stats_anki_capability_partial)
    AnalyticsAnkiCapabilityReason.NO_LINKED_SAMPLE ->
        stringResource(KMR.strings.stats_anki_capability_no_linked_sample)
    AnalyticsAnkiCapabilityReason.INSUFFICIENT_SAMPLE ->
        stringResource(KMR.strings.stats_anki_capability_small_sample)
    AnalyticsAnkiCapabilityReason.PROVIDER_UNSUPPORTED ->
        stringResource(KMR.strings.stats_anki_capability_provider_unsupported)
    AnalyticsAnkiCapabilityReason.DATA_NOT_COLLECTED ->
        stringResource(KMR.strings.stats_anki_capability_not_collected)
}

@Composable
internal fun provenanceLabel(value: ProvenanceState): String = when (value) {
    ProvenanceState.AVAILABLE -> stringResource(KMR.strings.stats_available)
    ProvenanceState.PARTIAL -> stringResource(KMR.strings.stats_partial)
    ProvenanceState.REMOVED -> stringResource(KMR.strings.stats_removed)
    ProvenanceState.UNAVAILABLE -> stringResource(KMR.strings.stats_unavailable)
    ProvenanceState.LEGACY_AGGREGATE -> stringResource(KMR.strings.stats_legacy)
}

@Composable
internal fun maturityLabel(value: MaturityTier): String = when (value) {
    MaturityTier.UNKNOWN -> stringResource(KMR.strings.stats_maturity_unknown)
    MaturityTier.NEW -> stringResource(KMR.strings.stats_maturity_new)
    MaturityTier.LEARNING -> stringResource(KMR.strings.stats_maturity_learning)
    MaturityTier.YOUNG -> stringResource(KMR.strings.stats_maturity_young)
    MaturityTier.MATURE -> stringResource(KMR.strings.stats_maturity_mature)
    MaturityTier.UNAVAILABLE -> stringResource(KMR.strings.stats_unavailable)
    MaturityTier.STALE -> stringResource(KMR.strings.stats_stale)
}

@Composable
internal fun sessionStatusLabel(value: SessionStatus): String = when (value) {
    SessionStatus.ACTIVE -> stringResource(KMR.strings.stats_session_active)
    SessionStatus.COMPLETED -> stringResource(KMR.strings.stats_session_completed)
    SessionStatus.ABANDONED -> stringResource(KMR.strings.stats_session_abandoned)
    SessionStatus.DELETED -> stringResource(KMR.strings.stats_session_deleted)
}

@Composable
internal fun sourceKindLabel(value: SourceKind): String = when (value) {
    SourceKind.NOVEL_RANGE -> stringResource(KMR.strings.stats_source_kind_novel)
    SourceKind.MANGA_PAGE -> stringResource(KMR.strings.stats_source_kind_manga_page)
    SourceKind.MANGA_OCR_BLOCK -> stringResource(KMR.strings.stats_source_kind_manga_ocr)
    SourceKind.SUBTITLE_CUE -> stringResource(KMR.strings.stats_source_kind_subtitle)
    SourceKind.VIDEO_OCR_REGION -> stringResource(KMR.strings.stats_source_kind_video_ocr)
}

internal fun ReadingMetrics.characterValue(metric: CharacterMetric): Long =
    characters.valueFor(metric)

internal fun AnalyticsActivityTotals.characterValue(metric: CharacterMetric): Long = when (metric) {
    CharacterMetric.GROSS -> grossCharacters
    CharacterMetric.UNIQUE_SOURCE -> uniqueSourceCharacters
    CharacterMetric.NET_PROGRESS -> netCharacters
}

internal fun AnalyticsActivityTotals.hasActivity(metric: CharacterMetric): Boolean =
    characterValue(metric) > 0L || activeDurationMillis > 0L

internal fun movingAverage(
    points: List<AnalyticsTrendPoint>,
    trendMetric: StatsTrendMetric,
    metric: CharacterMetric,
    window: Int = 7,
): List<Pair<AnalyticsTrendPoint, Double>> =
    points.mapIndexed { index, point ->
        val start = (index - window + 1).coerceAtLeast(0)
        val values = points.subList(start, index + 1).map {
            it.metrics.trendValue(trendMetric, metric)
        }
        point to values.average()
    }

internal fun ReadingMetrics.trendValue(
    trendMetric: StatsTrendMetric,
    characterMetric: CharacterMetric,
): Long = when (trendMetric) {
    StatsTrendMetric.ACTIVE_TIME -> activeTime.value
    StatsTrendMetric.CHARACTERS -> characterValue(characterMetric)
    StatsTrendMetric.SESSIONS -> sessions.value
    StatsTrendMetric.CARDS -> cardsCreated.value
    StatsTrendMetric.NEW_CHARACTERS -> newCharacters.value
}

@Composable
internal fun titleSeriesSelectionLabel(selection: AnalyticsTitleSeriesSelection): String = when (selection) {
    AnalyticsTitleSeriesSelection.TOP_CHARACTERS ->
        stringResource(KMR.strings.stats_title_series_top)
    AnalyticsTitleSeriesSelection.MOST_RECENT ->
        stringResource(KMR.strings.stats_title_series_recent)
}

@Composable
internal fun formatTrendValue(value: Long, trendMetric: StatsTrendMetric): String =
    if (trendMetric == StatsTrendMetric.ACTIVE_TIME) {
        formatDuration(value)
    } else {
        formatCount(value)
    }

internal fun formatCount(value: Long): String = NumberFormat.getIntegerInstance().format(value)

@Composable
internal fun pluralCount(resource: PluralsResource, count: Int): String =
    pluralStringResource(resource, count, formatCount(count.toLong()))

internal fun formatRate(value: Double): String = NumberFormat.getIntegerInstance().format(value.roundToInt())

internal fun formatDecimal(value: Double): String =
    NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(value)

internal fun formatPercent(value: Double): String =
    NumberFormat.getPercentInstance().apply { maximumFractionDigits = 1 }.format(value)

@Composable
internal fun formatDuration(millis: Long): String {
    val parts = statsDurationParts(millis)
    if (parts.lessThanSecond) {
        return stringResource(KMR.strings.stats_duration_less_than_second)
    }
    if (parts.hours == 0L && parts.minutes == 0L && parts.seconds > 0L) {
        return pluralStringResource(
            KMR.plurals.stats_duration_seconds,
            parts.seconds.toInt(),
            parts.seconds,
        )
    }
    val minuteText = pluralStringResource(
        KMR.plurals.stats_duration_minutes,
        parts.minutes.toInt(),
        parts.minutes,
    )
    if (parts.hours == 0L) return minuteText
    return stringResource(
        KMR.strings.stats_duration_hours_minutes,
        pluralStringResource(KMR.plurals.stats_duration_hours, parts.hours.toInt(), parts.hours),
        minuteText,
    )
}

@Composable
internal fun formatDurationCompact(millis: Long): String {
    val parts = statsDurationParts(millis)
    if (parts.lessThanSecond) {
        return stringResource(KMR.strings.stats_duration_less_than_second)
    }
    return when {
        parts.hours > 0L -> stringResource(
            KMR.strings.stats_duration_compact_hours_minutes,
            parts.hours,
            parts.minutes,
        )
        parts.minutes > 0L -> stringResource(KMR.strings.stats_duration_compact_minutes, parts.minutes)
        else -> stringResource(KMR.strings.stats_duration_compact_seconds, parts.seconds)
    }
}

internal fun formatInstant(epochMillis: Long): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(Locale.getDefault())
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(epochMillis))

internal fun formatHour(hourOfDay: Int): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        .withLocale(Locale.getDefault())
        .format(LocalTime.of(hourOfDay, 0))

@Composable
internal fun formatDateRange(
    start: ImmersionLocalDate,
    endInclusive: ImmersionLocalDate,
): String = if (start == endInclusive) {
    formatLocalDate(start)
} else {
    stringResource(
        KMR.strings.stats_date_range,
        formatLocalDate(start),
        formatLocalDate(endInclusive),
    )
}

internal fun formatLocalDate(date: ImmersionLocalDate): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        .withLocale(Locale.getDefault())
        .format(date.toLocalDate())

internal const val DEFAULT_GOAL_WINDOW_DAYS = 30L
internal const val MAX_GOAL_CHECK_IN_NOTE_LENGTH = 500
private const val SESSION_RELINK_TARGET_LIMIT = 20
@Composable
private fun SessionRelinkPreview(preview: ImmersionTitleMutationPreview) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(KMR.strings.stats_title_mutation_preview),
            style = MaterialTheme.typography.labelLarge,
        )
        MetricLine(stringResource(KMR.strings.stats_sessions), formatCount(preview.sessions))
        MetricLine(stringResource(KMR.strings.stats_title_mutation_events), formatCount(preview.events))
        MetricLine(stringResource(KMR.strings.stats_source_units), formatCount(preview.sourceUnits))
        MetricLine(
            stringResource(KMR.strings.stats_title_mutation_anki_operations),
            formatCount(preview.ankiOperations),
        )
        Text(
            stringResource(
                if (preview.canApply) {
                    KMR.strings.stats_title_mutation_ready
                } else {
                    KMR.strings.stats_title_mutation_blocked
                },
            ),
            color = if (preview.canApply) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.error
            },
        )
        preview.blockers.forEach { blocker ->
            Text(titleMutationBlockerLabel(blocker), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun NoticeCard(text: String) = NoticeCard(listOf(text))

@Composable
private fun MetricLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(value, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

