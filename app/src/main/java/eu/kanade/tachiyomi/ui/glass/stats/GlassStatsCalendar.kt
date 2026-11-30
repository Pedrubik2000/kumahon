package eu.kanade.tachiyomi.ui.glass.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassIcon
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/**
 * An always-open month grid, Monday first: previous / next month buttons, today ringed in ice, the picked day a white filled circle.
 * Days before [minDate] are dimmed and cannot be picked. The shown month follows [selected] when it changes.
 */
@Composable
internal fun GlassCalendar(selected: LocalDate, today: LocalDate, minDate: LocalDate?, onPick: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(YearMonth.from(selected)) }
    LaunchedEffect(selected, minDate) { shown = YearMonth.from(selected) }
    val locale = Locale.getDefault()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            MonthButton("chevLeft", stringResource(MR.strings.glass_stats_g_prev_month)) { shown = shown.minusMonths(1) }
            Text(
                shown.month.getDisplayName(TextStyle.FULL_STANDALONE, locale) + " " + shown.year,
                Modifier.weight(1f),
                fontSize = Glass.label,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            MonthButton("chevRight", stringResource(MR.strings.glass_stats_g_next_month_btn)) { shown = shown.plusMonths(1) }
        }
        Row(Modifier.fillMaxWidth()) {
            DayOfWeek.entries.forEach {
                Text(
                    it.getDisplayName(TextStyle.SHORT, locale),
                    Modifier.weight(1f),
                    color = Glass.secondary,
                    fontSize = Glass.caption,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
        val offset = shown.atDay(1).dayOfWeek.value - 1
        val rows = (offset + shown.lengthOfMonth() + 6) / 7
        repeat(rows) { r ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { c ->
                    val dayNo = r * 7 + c - offset + 1
                    Box(Modifier.weight(1f).height(40.dp), contentAlignment = Alignment.Center) {
                        if (dayNo in 1..shown.lengthOfMonth()) {
                            val date = shown.atDay(dayNo)
                            val pickable = minDate == null || date >= minDate
                            val isSelected = date == selected
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .clip(RectangleShape)
                                    .then(
                                        when {
                                            isSelected -> Modifier.background(Color.White)
                                            date == today -> Modifier.border(1.5.dp, Glass.ice, RectangleShape)
                                            else -> Modifier
                                        },
                                    )
                                    .clickable(enabled = pickable) { onPick(date) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    dayNo.toString(),
                                    color = when {
                                        isSelected -> Color.Black
                                        pickable -> Color.White
                                        else -> Glass.secondary.copy(alpha = 0.35f)
                                    },
                                    fontSize = Glass.body,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthButton(icon: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(RectangleShape).border(1.dp, Glass.line, RectangleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { GlassIcon(icon, size = 18.dp, contentDescription = description) }
}
