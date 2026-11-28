package eu.kanade.tachiyomi.ui.glass.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.Meter
import eu.kanade.presentation.glass.Pill
import eu.kanade.presentation.glass.glassPanel
import eu.kanade.presentation.more.stats.StatsScreenState
import eu.kanade.presentation.more.stats.StatsSection
import eu.kanade.presentation.more.stats.collectionLoadState
import eu.kanade.presentation.more.stats.formatGoalValue
import eu.kanade.presentation.more.stats.pluralCount
import eu.kanade.tachiyomi.ui.stats.StatsGoalForecastPresentation
import eu.kanade.tachiyomi.ui.stats.StatsScreenModel
import eu.kanade.tachiyomi.ui.stats.statsGoalForecastPresentation
import tachiyomi.domain.immersion.model.AnalyticsGoalProgress
import tachiyomi.domain.immersion.model.ImmersionGoal
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.round

/** The goal whose forecast is [isAvailable] and whose [epochDay] is earliest; null when no goal has a forecast date. */
internal fun <T> soonestForecast(items: List<T>, isAvailable: (T) -> Boolean, epochDay: (T) -> Long?): T? =
    items.filter(isAvailable).mapNotNull { i -> epochDay(i)?.let { i to it } }.minByOrNull { it.second }?.first

/** The Goals tab in Glass (mockup C, card 5): tiles, "New goal", one card per goal. Edit / Archive / Check in use the Glass goal boxes and the model calls. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GlassStatsGoals(state: StatsScreenState.Success, model: StatsScreenModel, narrow: Boolean, listState: LazyListState) {
    val section = state.sections.goals
    val goals = section.value?.value.orEmpty()
    val loadState = section.collectionLoadState(goals.isNotEmpty())
    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ImmersionGoal?>(null) }
    var checkingIn by remember { mutableStateOf<ImmersionGoal?>(null) }
    var archiving by remember { mutableStateOf<ImmersionGoal?>(null) }
    TabList(listState) {
        refreshLine(section.refreshingOverContent())
        block {
            val today = goals.filter { it.todayTarget > 0.0 }
            val streak = goals.maxOfOrNull { it.currentStreakDays } ?: 0
            val parts = buildList {
                if (today.isNotEmpty()) add(stringResource(MR.strings.glass_stats_g_summary, today.count { it.todayAchieved >= it.todayTarget }, today.size))
                if (streak > 0) add(stringResource(MR.strings.glass_stats_g_summary_streak, pluralCount(KMR.plurals.stats_day_count, streak)))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(parts.joinToString(" · "), Modifier.weight(1f), fontSize = Glass.body)
                Pill(stringResource(MR.strings.glass_stats_new_goal), { editing = null; showEditor = true }, small = true, icon = "plus")
            }
        }
        when {
            loadState.showContent -> goals.chunked(if (narrow) 1 else 2).forEach { pair ->
                block {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        pair.forEach { g ->
                            GoalCard(
                                g,
                                Modifier.weight(1f),
                                onEdit = { editing = g.goal; showEditor = true },
                                onArchive = { archiving = g.goal },
                                onCheckIn = { checkingIn = g.goal },
                            )
                        }
                        if (pair.size == 1 && !narrow) Spacer(Modifier.weight(1f))
                    }
                }
            }
            loadState.showError -> block { Pill(stringResource(KMR.strings.stats_retry_section), { model.retrySection(StatsSection.GOALS) }, small = true) }
            loadState.showLoading -> block { Text(stringResource(MR.strings.glass_stats_loading), color = Glass.secondary, fontSize = Glass.body) }
            else -> block { Text(stringResource(MR.strings.glass_stats_g_none), color = Glass.secondary, fontSize = Glass.body) }
        }
    }
    archiving?.let { goal ->
        GlassConfirm(
            stringResource(MR.strings.glass_stats_g_archive_ask),
            stringResource(MR.strings.glass_stats_g_archive),
            confirmEnabled = true,
            onConfirm = {
                archiving = null
                model.archiveGoal(goal)
            },
            onDismiss = { archiving = null },
        ) { Note(stringResource(MR.strings.glass_stats_g_archive_sum)) }
    }
    if (showEditor) {
        GlassGoalEditor(
            original = editing,
            hasTitleScope = editing?.titleId != null || state.filter.titleId != null,
            onDismiss = { showEditor = false },
            onSave = { values ->
                if (model.saveGoal(values, editing)) {
                    showEditor = false
                    true
                } else {
                    false
                }
            },
        )
    }
    checkingIn?.let { goal ->
        GlassGoalCheckIn(
            onDismiss = { checkingIn = null },
            onConfirm = { note ->
                model.checkInGoal(goal.id, note)
                checkingIn = null
            },
        )
    }
}

/** One goal card (mockup B): what the goal is, a headline with its state, the bar, a few plain sentences, then the buttons. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalCard(g: AnalyticsGoalProgress, modifier: Modifier, onEdit: () -> Unit, onArchive: () -> Unit, onCheckIn: () -> Unit) {
    val goal = g.goal
    val metric = goal.metric
    val manual = goal.type == "MANUAL" || metric == "manual"
    val daily = goal.period == "DAILY" || goal.type == "PERPETUAL_DAILY"
    val forecast = statsGoalForecastPresentation(g)
    val perDay = manual || daily
    val fraction = when {
        perDay && g.todayTarget > 0.0 -> (g.todayAchieved / g.todayTarget).coerceIn(0.0, 1.0).toFloat()
        g.targetToDate > 0 -> (g.achieved / g.targetToDate).coerceIn(0.0, 1.0).toFloat()
        else -> 0f
    }
    val label = plainGoalMetric(metric)
    val line = when {
        manual -> stringResource(MR.strings.glass_stats_g_line_manual)
        daily -> stringResource(MR.strings.glass_stats_g_line_daily, label, formatGoalValue(metric, goal.target))
        goal.endDate != null -> stringResource(MR.strings.glass_stats_g_line_by, label, formatGoalValue(metric, goal.target), shortDate(goal.endDate!!))
        else -> stringResource(MR.strings.glass_stats_g_line_total, label, formatGoalValue(metric, goal.target))
    }
    val today = LocalDate.now()
    val startsLater = goal.startDate?.let { it.toLocalDate() > today } == true
    val expected = g.expectedBeforeToday
    val headline = when {
        startsLater -> stringResource(MR.strings.glass_stats_g_starts_later, shortDate(goal.startDate!!))
        perDay && g.todayTarget <= 0.0 -> stringResource(MR.strings.glass_stats_g_rest_today)
        perDay && g.todayAchieved >= g.todayTarget -> stringResource(MR.strings.glass_stats_g_done_today)
        manual -> stringResource(MR.strings.glass_stats_g_not_done)
        perDay -> stringResource(MR.strings.glass_stats_g_left_today, formatGoalValue(metric, g.todayTarget - g.todayAchieved))
        g.achieved >= g.target -> stringResource(MR.strings.glass_stats_g_reached)
        expected == null -> stringResource(MR.strings.glass_stats_g_left, formatGoalValue(metric, g.target - g.achieved))
        g.achieved >= expected -> stringResource(MR.strings.glass_stats_g_on_track)
        else -> stringResource(MR.strings.glass_stats_g_behind, formatGoalValue(metric, ceil(expected - g.achieved)))
    }
    Column(modifier.glassPanel(Glass.r16).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(line, color = Glass.secondary, fontSize = Glass.caption)
        Text(headline, fontSize = Glass.heading, fontWeight = FontWeight.SemiBold)
        Meter(fraction, Modifier.fillMaxWidth(), color = Glass.ice)
        if (manual && g.todayTarget > 0.0 && g.todayTarget < 1.0 && g.todayAchieved < g.todayTarget) {
            Sentence(stringResource(MR.strings.glass_stats_g_light_day))
        } else if (!manual && daily && g.todayTarget > 0.0) {
            Sentence(stringResource(MR.strings.glass_stats_g_today, formatGoalValue(metric, g.todayAchieved), formatGoalValue(metric, g.todayTarget)))
        }
        if (manual) {
            Unit
        } else if (perDay) {
            if (g.targetToDate > 0.0 && !startsLater) Sentence(stringResource(MR.strings.glass_stats_g_since, formatGoalValue(metric, g.achieved), formatGoalValue(metric, g.targetToDate)), dim = true)
        } else {
            Sentence(stringResource(MR.strings.glass_stats_g_have, formatGoalValue(metric, g.achieved), formatGoalValue(metric, g.target)))
            if (expected != null && expected > 0.0 && g.achieved < g.target && goal.endDate?.let { it.toLocalDate() < today } != true) Sentence(stringResource(MR.strings.glass_stats_g_should_have, formatGoalValue(metric, ceil(expected))), dim = true)
        }
        if (!manual) g.pacePerDay?.let { Sentence(stringResource(MR.strings.glass_stats_g_since_pace, formatGoalValue(metric, round(it))), dim = true) }
        val seven = g.rollingSevenDayPace
        val thirty = g.rollingThirtyDayPace
        when {
            manual -> Unit
            seven != null && thirty != null -> Sentence(stringResource(MR.strings.glass_stats_g_lately_both, formatGoalValue(metric, round(seven)), formatGoalValue(metric, round(thirty))), dim = true)
            seven != null -> Sentence(stringResource(MR.strings.glass_stats_g_lately_7, formatGoalValue(metric, round(seven))), dim = true)
            thirty != null -> Sentence(stringResource(MR.strings.glass_stats_g_lately_30, formatGoalValue(metric, round(thirty))), dim = true)
        }
        g.requiredPacePerActiveDay?.takeIf { it > 0.0 }?.let {
            val left = pluralCount(KMR.plurals.stats_day_count, g.remainingActiveDays ?: 0)
            val end = goal.endDate
            Sentence(
                if (end != null) {
                    stringResource(MR.strings.glass_stats_g_need_by, shortDate(end), formatGoalValue(metric, ceil(it)), left)
                } else {
                    stringResource(MR.strings.glass_stats_g_need, formatGoalValue(metric, ceil(it)), left)
                },
            )
        }
        when (forecast) {
            StatsGoalForecastPresentation.AVAILABLE -> g.projectedCompletionDate?.let { Sentence(stringResource(MR.strings.glass_stats_g_finish_on, shortDate(it)), dim = true) }
            StatsGoalForecastPresentation.PARTIAL -> Sentence(stringResource(MR.strings.glass_stats_g_finish_partial), dim = true)
            StatsGoalForecastPresentation.UNAVAILABLE -> Sentence(stringResource(MR.strings.glass_stats_g_finish_none), dim = true)
            StatsGoalForecastPresentation.STALE -> Sentence(stringResource(MR.strings.glass_stats_g_finish_stale), dim = true)
            StatsGoalForecastPresentation.NONE -> Unit
        }
        if (g.longestStreakDays > 0) {
            Sentence(
                stringResource(
                    MR.strings.glass_stats_g_streak,
                    pluralCount(KMR.plurals.stats_day_count, g.currentStreakDays),
                    pluralCount(KMR.plurals.stats_day_count, g.longestStreakDays),
                ),
                dim = true,
            )
        }
        if (g.isRestDay && goal.endDate?.let { it.toLocalDate() < today } != true) {
            Sentence(stringResource(MR.strings.glass_stats_g_rest_day, today.dayOfWeek.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault())), dim = true)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (manual) Pill(stringResource(MR.strings.glass_stats_g_check_in), onCheckIn, small = true, icon = "check")
            Pill(stringResource(MR.strings.glass_stats_g_edit), onEdit, small = true, icon = "pencil")
            Pill(stringResource(MR.strings.glass_stats_g_archive), onArchive, small = true, icon = "folder")
        }
    }
}

@Composable
private fun Sentence(text: String, dim: Boolean = false) =
    Text(text, color = if (dim) Glass.secondary else Color.White, fontSize = Glass.body)

@Composable
internal fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), color = Glass.secondary, fontSize = Glass.caption)
        Text(value, Modifier.weight(1f), fontSize = Glass.caption, textAlign = TextAlign.End)
    }
}

@Composable
internal fun Note(text: String) = Text(text, color = Glass.secondary, fontSize = Glass.caption)
