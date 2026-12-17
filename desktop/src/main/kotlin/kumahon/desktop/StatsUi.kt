package kumahon.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class StatsPart(val label: String) { OVERVIEW("Overview"), TITLES("Titles"), SESSIONS("Sessions") }

private val WHEN = DateTimeFormatter.ofPattern("EEE d MMM, H:mm")

@Composable
fun StatsScreen(log: ReadingLog, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault(), initialPart: StatsPart = StatsPart.OVERVIEW) {
    var part by remember { mutableStateOf(initialPart) }
    var range by remember { mutableStateOf(StatsRange.MONTH) }
    val all = remember(log) { log.everything() }
    val s = summarize(all, range, today, zone)
    ProvideTextStyle(Look.base) {
        Column(Modifier.fillMaxSize().background(Look.page).verticalScroll(rememberScrollState()).padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.widthIn(max = 1100.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Stats", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) { StatsPart.entries.forEach { p -> Opt(p.label, part == p) { part = p } } }
                Row(verticalAlignment = Alignment.CenterVertically) { StatsRange.entries.forEach { r -> Opt(r.label, range == r) { range = r } } }
                if (all.isEmpty()) {
                    Text("No reading on this PC yet. Time and characters are recorded while you read here.", color = Look.quiet)
                    return@Column
                }
                when (part) {
                    StatsPart.OVERVIEW -> Overview(s) { part = StatsPart.TITLES }
                    StatsPart.TITLES -> Titles(s.titles)
                    StatsPart.SESSIONS -> Sessions(s.list, zone)
                }
            }
        }
    }
}

@Composable
private fun Overview(s: StatsSummary, allTitles: () -> Unit) {
    val tiles = listOf(
        Triple(duration(s.ms), "active time", null),
        Triple(count(s.chars.toLong()), "characters read", null),
        Triple(s.charsPerHour?.let { count(it) } ?: "-", "characters / hour", null),
        Triple(s.streak.toString(), "day streak", "longest ${s.longest}"),
        Triple(count(s.sessions.toLong()), "sessions", null),
    )
    tiles.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            row.forEach { (value, label, note) ->
                Column(Modifier.weight(1f).heightIn(min = 112.dp).padding(vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(value, fontSize = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(label, color = Look.quiet, maxLines = 1)
                    note?.let { Text(it, color = Look.accent, maxLines = 1) }
                }
            }
            repeat(3 - row.size) { Box(Modifier.weight(1f)) }
        }
    }
    Caps("Last 14 days")
    Bars(s.days)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Caps("Titles", Modifier.weight(1f))
        if (s.titles.size > 5) Text("View all", color = Look.accent, modifier = Modifier.clickable(onClick = allTitles).padding(start = 12.dp))
    }
    Titles(s.titles.take(5))
}

@Composable
private fun Bars(days: List<Pair<LocalDate, Long>>) {
    val top = days.maxOf { it.second }.coerceAtLeast(1L)
    Row(Modifier.fillMaxWidth().height(160.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        days.forEach { (day, ms) ->
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                Text(if (ms > 0) duration(ms) else "", color = Look.quiet, fontSize = 12.sp, maxLines = 1)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight((ms.toFloat() / top).coerceAtLeast(0.02f)).background(if (ms > 0) Look.accent else Look.track))
                }
                Text(day.dayOfMonth.toString(), color = Look.quiet, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun Titles(titles: List<TitleStat>) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        titles.forEach { t ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(t.series, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${duration(t.ms)} · ${count(t.chars.toLong())} characters · ${t.sessions} session${if (t.sessions == 1) "" else "s"}", color = Look.quiet, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Sessions(list: List<ReadingSession>, zone: ZoneId) {
    if (list.isEmpty()) {
        Text("No sessions in this period.", color = Look.quiet)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        list.forEach { s ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("${s.series} · ${s.volume}", fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${WHEN.format(Instant.ofEpochMilli(s.start).atZone(zone))} · ${duration(s.ms)} · ${count(s.chars.toLong())} characters · ${s.pages} ${if (s.pages == 1) "page" else "pages"}", color = Look.quiet, maxLines = 1)
            }
        }
    }
}
