package eu.kanade.tachiyomi.ui.glass.stats

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassChip
import eu.kanade.presentation.glass.Pill
import eu.kanade.presentation.glass.glassPanel
import eu.kanade.presentation.more.stats.DEFAULT_GOAL_WINDOW_DAYS
import eu.kanade.presentation.more.stats.MAX_GOAL_CHECK_IN_NOTE_LENGTH
import eu.kanade.presentation.more.stats.goalMetricLabel
import eu.kanade.presentation.more.stats.goalMultiplierLabel
import eu.kanade.presentation.more.stats.pluralCount
import eu.kanade.tachiyomi.ui.stats.ACTIVE_TIME_GOAL_METRIC
import eu.kanade.tachiyomi.ui.stats.SOURCE_UNITS_GOAL_METRIC
import eu.kanade.tachiyomi.ui.stats.StatsGoalEditMode
import eu.kanade.tachiyomi.ui.stats.StatsGoalEditorValues
import eu.kanade.tachiyomi.ui.stats.StatsGoalKind
import eu.kanade.tachiyomi.ui.stats.suggestedStatsGoalWeekdayMultipliers
import eu.kanade.tachiyomi.ui.stats.toStatsGoalEditorValues
import tachiyomi.domain.immersion.model.ImmersionGoal
import tachiyomi.domain.immersion.model.ImmersionLocalDate
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.format.TextStyle as DayStyle
import java.util.Locale

/** What a goal can count (the Classic list, in its order). */
private val GoalMetrics = listOf(
    ACTIVE_TIME_GOAL_METRIC,
    "gross_characters",
    "unique_source_characters",
    "net_characters",
    SOURCE_UNITS_GOAL_METRIC,
    "sessions",
    "cards",
    "new_characters",
)

private val DateKinds = setOf(StatsGoalKind.DATE_BOUND_TOTAL, StatsGoalKind.FINISH_TITLE_BY_DATE)

/**
 * The values the goal box saves, or null when it must not save: the start date is not a date, or a finish-title goal has no
 * title. A bad end date gives no end date (the model's own check then refuses it), as in the Classic box.
 */
internal fun goalEditorValues(
    kind: StatsGoalKind,
    metric: String,
    target: String,
    startText: String,
    endText: String,
    weekdayMultipliers: Map<DayOfWeek, Double>,
    editMode: StatsGoalEditMode,
    hasTitleScope: Boolean,
): StatsGoalEditorValues? {
    if (kind == StatsGoalKind.FINISH_TITLE_BY_DATE && !hasTitleScope) return null
    val start = runCatching { ImmersionLocalDate.from(LocalDate.parse(startText.trim())) }.getOrNull() ?: return null
    val end = if (kind in DateKinds) runCatching { ImmersionLocalDate.from(LocalDate.parse(endText.trim())) }.getOrNull() else null
    return StatsGoalEditorValues(
        kind = kind,
        metric = when (kind) {
            StatsGoalKind.FINISH_TITLE_BY_DATE -> SOURCE_UNITS_GOAL_METRIC
            StatsGoalKind.MANUAL -> "manual"
            else -> metric
        },
        inputTarget = if (kind == StatsGoalKind.MANUAL) 1.0 else target.toDoubleOrNull() ?: Double.NaN,
        startDate = start,
        endDate = end,
        weekdayMultipliers = weekdayMultipliers,
        editMode = editMode,
    )
}

/** What a goal counts, in the words the detail pages use (Classic says gross exposure, unique source, net progress, source units). */
@Composable
internal fun plainGoalMetric(value: String): String = when (value) {
    "gross_characters" -> stringResource(MR.strings.glass_stats_m_chars)
    "unique_source_characters" -> stringResource(MR.strings.glass_stats_d_new_text)
    "net_characters" -> stringResource(MR.strings.glass_stats_d_moved_ahead)
    SOURCE_UNITS_GOAL_METRIC -> stringResource(MR.strings.glass_stats_d_pages_seen)
    else -> goalMetricLabel(value)
}

/** A dark glass box over the page: the panel, a scrolling body, 24 dp inside; [footer] (Close / Save) stays under the scroll. */
@Composable
internal fun GlassDialog(
    onDismiss: () -> Unit,
    maxWidth: Dp = 680.dp,
    footer: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .padding(16.dp)
                .widthIn(max = maxWidth)
                .fillMaxWidth()
                .heightIn(max = if (footer == null) 640.dp else 760.dp)
                .glassPanel(Glass.r16),
        ) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
            footer?.let {
                Row(
                    Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    content = it,
                )
            }
        }
    }
}

/** A labelled text field in the Glass look; an invalid one gets the ice outline (no red). */
@Composable
internal fun GlassField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    singleLine: Boolean = true,
    minHeight: Dp = Glass.button,
    keyboardType: KeyboardType = KeyboardType.Text,
    invalid: Boolean = false,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = Glass.secondary, fontSize = Glass.caption)
        androidx.compose.foundation.layout.Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = minHeight)
                .clip(RoundedCornerShape(Glass.r12))
                .background(Glass.page)
                .border(1.dp, if (invalid) Glass.ice else Glass.line, RoundedCornerShape(Glass.r12))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = singleLine,
                textStyle = TextStyle(color = Color.White, fontSize = Glass.label),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        hint?.let { Text(it, color = Glass.secondary, fontSize = Glass.caption) }
    }
}

/** "Sat, Nov 28, 2026" in the device's language. */
private fun pickedDateText(date: LocalDate): String {
    val locale = Locale.getDefault()
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "yMMMEd"), locale).format(date)
}

private fun plainNumber(value: Double): String = if (value % 1.0 == 0.0 && value < 1e15) value.toLong().toString() else value.toString()

@Composable
private fun plainKind(kind: StatsGoalKind): String = stringResource(
    when (kind) {
        StatsGoalKind.DAILY -> MR.strings.glass_stats_g_kind_daily
        StatsGoalKind.DATE_BOUND_TOTAL -> MR.strings.glass_stats_g_kind_total
        StatsGoalKind.FINISH_TITLE_BY_DATE -> MR.strings.glass_stats_g_kind_finish
        StatsGoalKind.TOTAL -> MR.strings.glass_stats_g_kind_open
        StatsGoalKind.MANUAL -> MR.strings.glass_stats_g_kind_manual
    },
)

/** A read-only box showing the picked date (the calendar next to it is how it is changed). */
@Composable
private fun DateBox(text: String) {
    androidx.compose.foundation.layout.Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Glass.button)
            .clip(RoundedCornerShape(Glass.r12))
            .background(Glass.page)
            .border(1.dp, Glass.ice, RoundedCornerShape(Glass.r12))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(text, fontSize = Glass.label) }
}

/**
 * The new / edit goal box (mockup B): kind, what to count, amount and weekdays on the left; the dates panel (Starts / Ends, quick
 * picks, an always-open month) on the right, or under the left column below 840 dp. Same checks and callbacks as before.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GlassGoalEditor(
    original: ImmersionGoal?,
    hasTitleScope: Boolean,
    onDismiss: () -> Unit,
    onSave: (StatsGoalEditorValues) -> Boolean,
) {
    val today = remember { ImmersionLocalDate.from(LocalDate.now()) }
    val todayDate = today.toLocalDate()
    val key1 = original?.id
    val key2 = original?.updatedAtEpochMillis
    val initial = remember(key1, key2) { original?.toStatsGoalEditorValues(today) }
    var kind by remember(key1, key2) { mutableStateOf(initial?.kind ?: StatsGoalKind.DAILY) }
    var metric by remember(key1, key2) { mutableStateOf(initial?.metric?.takeIf { it in GoalMetrics } ?: GoalMetrics.first()) }
    var target by remember(key1, key2) { mutableStateOf(initial?.inputTarget?.let(::plainNumber).orEmpty()) }
    var startDate by remember(key1, key2) { mutableStateOf((initial?.startDate ?: today).toLocalDate()) }
    var endDate by remember(key1, key2) {
        mutableStateOf(initial?.endDate?.toLocalDate() ?: todayDate.plusDays(DEFAULT_GOAL_WINDOW_DAYS))
    }
    var multipliers by remember(key1, key2) { mutableStateOf(initial?.weekdayMultipliers ?: suggestedStatsGoalWeekdayMultipliers()) }
    var editMode by remember(key1, key2) { mutableStateOf(StatsGoalEditMode.PROSPECTIVE) }
    var pickingEnd by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }
    val hasEnd = kind in DateKinds
    val endMode = pickingEnd && hasEnd
    val wide = LocalConfiguration.current.screenWidthDp >= 840
    val titleMissing = kind == StatsGoalKind.FINISH_TITLE_BY_DATE && !hasTitleScope
    val errorText = when {
        titleMissing -> stringResource(MR.strings.glass_stats_g_err_title)
        invalid -> stringResource(MR.strings.glass_stats_g_err_invalid)
        else -> null
    }
    val picked = if (endMode) endDate else startDate
    val pick: (LocalDate) -> Unit = { d ->
        invalid = false
        if (endMode) {
            endDate = d
        } else {
            startDate = d
            if (endDate < d) endDate = d
        }
    }
    val quick = if (endMode) {
        listOf(
            stringResource(MR.strings.glass_stats_g_end_month) to YearMonth.from(todayDate).atEndOfMonth(),
            stringResource(MR.strings.glass_stats_g_end_year) to LocalDate.of(todayDate.year, 12, 31),
            stringResource(MR.strings.glass_stats_g_in_30) to todayDate.plusDays(30),
        ).filter { it.second >= startDate }
    } else {
        listOf(
            stringResource(MR.strings.glass_stats_g_today_chip) to todayDate,
            stringResource(MR.strings.glass_stats_g_tomorrow) to todayDate.plusDays(1),
            stringResource(MR.strings.glass_stats_g_next_monday) to todayDate.with(TemporalAdjusters.next(DayOfWeek.MONDAY)),
            stringResource(MR.strings.glass_stats_g_next_month) to todayDate.withDayOfMonth(1).plusMonths(1),
        )
    }
    val left: @Composable ColumnScope.() -> Unit = {
        Text(stringResource(MR.strings.glass_stats_g_kind), color = Glass.secondary, fontSize = Glass.caption)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StatsGoalKind.entries.forEach {
                GlassChip(plainKind(it), selected = kind == it, onClick = { kind = it; invalid = false })
            }
        }
        Text(stringResource(MR.strings.glass_stats_g_count), color = Glass.secondary, fontSize = Glass.caption)
        if (kind != StatsGoalKind.FINISH_TITLE_BY_DATE && kind != StatsGoalKind.MANUAL) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GoalMetrics.forEach { GlassChip(plainGoalMetric(it), selected = metric == it, onClick = { metric = it }) }
            }
        } else {
            Text(goalMetricLabel(if (kind == StatsGoalKind.MANUAL) "manual" else SOURCE_UNITS_GOAL_METRIC), color = Glass.secondary, fontSize = Glass.body)
        }
        if (kind != StatsGoalKind.MANUAL) {
            val daily = kind == StatsGoalKind.DAILY
            val unitIsTime = kind != StatsGoalKind.FINISH_TITLE_BY_DATE && metric == ACTIVE_TIME_GOAL_METRIC
            val shownMetric = if (kind == StatsGoalKind.FINISH_TITLE_BY_DATE) SOURCE_UNITS_GOAL_METRIC else metric
            GlassField(
                target,
                { target = it; invalid = false },
                when {
                    unitIsTime && daily -> stringResource(MR.strings.glass_stats_g_amount_min_day)
                    unitIsTime -> stringResource(MR.strings.glass_stats_g_amount_min_total)
                    daily -> stringResource(MR.strings.glass_stats_g_amount_day, plainGoalMetric(shownMetric))
                    else -> stringResource(MR.strings.glass_stats_g_amount_total, plainGoalMetric(shownMetric))
                },
                Modifier.widthIn(min = 150.dp, max = 260.dp),
                keyboardType = KeyboardType.Decimal,
                invalid = invalid,
            )
        }
        Text(stringResource(MR.strings.glass_stats_g_weekdays), color = Glass.secondary, fontSize = Glass.caption)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DayOfWeek.entries.forEach { day ->
                val value = multipliers.getValue(day)
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    GlassChip(
                        when (value) {
                            1.0 -> stringResource(MR.strings.glass_stats_g_full)
                            0.5 -> stringResource(MR.strings.glass_stats_g_half)
                            0.0 -> stringResource(MR.strings.glass_stats_g_rest)
                            else -> goalMultiplierLabel(value)
                        },
                        selected = value >= 1.0,
                        onClick = { multipliers = multipliers + (day to nextMultiplier(value)); invalid = false },
                        borderColor = if (value > 0.0 && value < 1.0) Glass.ice else Glass.line,
                    )
                    Text(day.getDisplayName(DayStyle.SHORT, Locale.getDefault()), color = Glass.secondary, fontSize = Glass.caption)
                }
            }
        }
        Note(stringResource(MR.strings.glass_stats_g_weekday_note))
        Note(stringResource(MR.strings.glass_stats_g_midnight))
        if (original != null) {
            Text(stringResource(MR.strings.glass_stats_g_when_change), color = Glass.secondary, fontSize = Glass.caption)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassChip(stringResource(MR.strings.glass_stats_g_keep), selected = editMode == StatsGoalEditMode.PROSPECTIVE, onClick = { editMode = StatsGoalEditMode.PROSPECTIVE })
                GlassChip(stringResource(MR.strings.glass_stats_g_restart), selected = editMode == StatsGoalEditMode.RESTART_HISTORY, onClick = { editMode = StatsGoalEditMode.RESTART_HISTORY })
            }
        }
    }
    val dates: @Composable ColumnScope.() -> Unit = {
        if (hasEnd) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassChip(stringResource(MR.strings.glass_stats_g_starts, pickedDateText(startDate)), selected = !endMode, onClick = { pickingEnd = false })
                GlassChip(stringResource(MR.strings.glass_stats_g_ends, pickedDateText(endDate)), selected = endMode, onClick = { pickingEnd = true })
            }
        } else {
            Text(stringResource(MR.strings.glass_stats_g_starts_on), color = Glass.secondary, fontSize = Glass.caption)
            DateBox(pickedDateText(startDate))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            quick.forEach { (label, date) -> GlassChip(label, selected = picked == date, onClick = { pick(date) }) }
        }
        GlassCalendar(picked, todayDate, if (endMode) startDate else null, pick)
        if (hasEnd) {
            val days = ChronoUnit.DAYS.between(startDate, endDate) + 1
            if (days in 1..3660) {
                val reading = (0 until days).count { (multipliers[startDate.plusDays(it).dayOfWeek] ?: 1.0) > 0.0 }
                Note(stringResource(MR.strings.glass_stats_g_range, pluralCount(KMR.plurals.stats_day_count, days.toInt()), reading))
            }
        } else {
            Note(stringResource(MR.strings.glass_stats_g_no_end))
        }
    }
    GlassDialog(
        onDismiss,
        maxWidth = if (wide) 1100.dp else 680.dp,
        footer = {
            errorText?.let { Text(it, Modifier.weight(1f), color = Glass.ice, fontSize = Glass.caption) }
            Pill(stringResource(MR.strings.glass_stats_g_close), onDismiss, small = true)
            Pill(
                stringResource(MR.strings.glass_stats_g_save),
                {
                    val values = goalEditorValues(kind, metric, target, startDate.toString(), endDate.toString(), multipliers, editMode, hasTitleScope)
                    invalid = values == null || !onSave(values)
                },
                small = true,
                primary = true,
            )
        },
    ) {
        Text(stringResource(if (original == null) MR.strings.glass_stats_new_goal else MR.strings.glass_stats_g_edit_title), fontSize = Glass.heading, fontWeight = FontWeight.SemiBold)
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp), content = left)
                Column(Modifier.width(380.dp).glassPanel(Glass.r12).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = dates)
            }
        } else {
            left()
            Column(Modifier.fillMaxWidth().glassPanel(Glass.r12).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = dates)
        }
    }
}

/** The check-in box of a manual habit: a private note (500 characters at most), Close and Check in. Same callbacks as the Classic GoalCheckInDialog. */
@Composable
internal fun GlassGoalCheckIn(onDismiss: () -> Unit, onConfirm: (String?) -> Unit) {
    var note by remember { mutableStateOf("") }
    GlassDialog(
        onDismiss,
        footer = {
            Pill(stringResource(MR.strings.glass_stats_g_close), onDismiss, small = true)
            Pill(stringResource(MR.strings.glass_stats_g_check_in), { onConfirm(note.trim().takeIf(String::isNotEmpty)) }, small = true, primary = true)
        },
    ) {
        Text(stringResource(MR.strings.glass_stats_g_check_in), fontSize = Glass.heading, fontWeight = FontWeight.SemiBold)
        GlassField(
            note,
            { note = it.take(MAX_GOAL_CHECK_IN_NOTE_LENGTH) },
            stringResource(MR.strings.glass_stats_g_note_label),
            singleLine = false,
            minHeight = 96.dp,
            hint = stringResource(KMR.strings.stats_goal_check_in_note_count, note.length, MAX_GOAL_CHECK_IN_NOTE_LENGTH),
        )
        Note(stringResource(MR.strings.glass_stats_g_note_privacy))
    }
}
