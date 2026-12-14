package kumahon.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chimahon.releases.EventKind
import chimahon.releases.ReleaseEvent
import chimahon.releases.VolState
import eu.kanade.tachiyomi.ui.glass.releases.GlassReleases
import eu.kanade.tachiyomi.ui.glass.releases.ReleaseItem
import eu.kanade.tachiyomi.ui.glass.releases.ReleasesFilter
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DAY = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
private val MONTH_DAY = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
private val MONTH_DAY_YEAR = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)
private val STAMP = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.ENGLISH)

private fun monthDay(d: LocalDate, today: LocalDate) = (if (d.year == today.year) MONTH_DAY else MONTH_DAY_YEAR).format(d)

fun stateLine(item: ReleaseItem, today: LocalDate): String {
    val row = item.row
    val date = row.date
    return when {
        row.state == VolState.ON_SOURCES && (date == null || date <= today) -> row.fetchSource?.let { "on $it · ready to fetch" } ?: "on a source · ready to fetch"
        date == null -> "no date announced yet"
        row.state == VolState.ANNOUNCED || date > today -> GlassReleases.daysTo(today, date).let { if (it == 1) "announced · tomorrow" else "announced · in $it days" }
        row.state == VolState.ON_SOURCES -> row.fetchSource?.let { "on $it · ready to fetch" } ?: "on a source · ready to fetch"
        row.state == VolState.ON_TABLET -> "on this PC"
        else -> {
            val ago = -GlassReleases.daysTo(today, date)
            val from = row.source
            when {
                ago <= 0 && from != null -> "out · date from $from"
                ago <= 0 -> "out · waiting for sources"
                from != null -> "out · $ago days ago · date from $from"
                else -> "out · $ago days ago · waiting for sources"
            }
        }
    }
}

fun eventLine(e: ReleaseEvent, title: String, today: LocalDate) = when (e.kind) {
    EventKind.OUT_TODAY -> "$title · Vol. ${e.vol} is out today"
    EventKind.ON_SOURCES -> "$title · Vol. ${e.vol} is on ${e.source ?: "a source"}"
    EventKind.DATE_CHANGED -> "$title · Vol. ${e.vol} date changed" + (e.newDate?.let { ": ${monthDay(it, today)}" } ?: "")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReleasesScreen(m: ReleasesModel, lib: LibraryModel, covers: CoverCache?, open: (Long) -> Unit) {
    val today = remember(m.state) { LocalDate.now(JST) }
    var filter by remember { mutableStateOf(ReleasesFilter.ALL) }
    var showUnwatched by remember { mutableStateOf(false) }
    val timeline = GlassReleases.build(m.state, today, filter, showUnwatched)
    fun name(id: Long) = lib.entries.firstOrNull { it.mediaId == id }?.let { it.native ?: it.romaji ?: it.english } ?: m.state.series.firstOrNull { it.anilistId == id }?.jpTitle.orEmpty()
    lib.message?.let { msg -> LaunchedEffect(msg) { kotlinx.coroutines.delay(3000); if (lib.message == msg) lib.message = null } }
    ProvideTextStyle(Look.base) {
      Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(Look.page).verticalScroll(rememberScrollState()).padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Releases", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    val at = m.state.lastRunAt
                    Text(
                        if (at == null) "${m.state.series.size} watched titles · not checked yet"
                        else "${m.state.series.size} watched titles · last checked " + STAMP.format(java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault())),
                        color = Look.quiet, fontSize = 13.sp,
                    )
                    m.error?.let { Text("Last check failed: $it", color = Look.accent, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
                Btn(if (m.checking) "Checking…" else "Check now", enabled = !m.checking) { m.checkNow() }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Opt("All", filter == ReleasesFilter.ALL) { filter = ReleasesFilter.ALL }
                Opt("Up to date", filter == ReleasesFilter.UP_TO_DATE) { filter = ReleasesFilter.UP_TO_DATE }
                if (timeline.unwatched > 0) Text(
                    "${timeline.unwatched} not watched · " + if (showUnwatched) "hide" else "show",
                    Modifier.clickable { showUnwatched = !showUnwatched }.padding(8.dp), color = Look.accent, fontSize = 13.sp,
                )
            }
            val events = m.state.pendingEvents
            if (events.isNotEmpty()) Column(Modifier.fillMaxWidth().background(Look.raised).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Caps("News", Modifier.weight(1f))
                    Text("Clear", Modifier.clickable { m.clearEvents() }.padding(8.dp), color = Look.accent, fontSize = 13.sp)
                }
                events.takeLast(20).reversed().forEach { e ->
                    Row(Modifier.clickable { open(e.anilistId) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(eventLine(e, name(e.anilistId), today), Modifier.weight(1f), fontSize = 14.sp)
                        if (e.kind == EventKind.ON_SOURCES) Btn("Fetch") { m.fetchVolume(e.anilistId, e.vol) }
                    }
                }
            }
            val attention = m.attention()
            if (attention.isNotEmpty()) Column(Modifier.fillMaxWidth().background(Look.raised).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Caps("Needs attention")
                attention.forEach { a ->
                    Text("${name(a.anilistId)} · Vol. ${a.vol}: auto-fetch failed ${a.fails} times", Modifier.clickable { open(a.anilistId) }, color = Look.accent, fontSize = 14.sp)
                }
            }
            if (timeline.isEmpty) {
                Text("Nothing is watched yet. The titles you are reading on AniList appear here after the first check.", color = Look.quiet)
            } else {
                val dayLabel = DAY.format(today) + " " + MONTH_DAY.format(today)
                if (timeline.past.isNotEmpty()) Caps("Out · past 3 months")
                timeline.past.forEach { s -> s.items.forEachIndexed { i, it -> ReleaseRow(it, i == 0, today, lib, covers, m, open) } }
                Text(
                    "TODAY · $dayLabel · " + (if (timeline.outToday == 0) "nothing out today" else "${timeline.outToday} out today") + (timeline.nextUp?.let { " · next: ${name(it.series.anilistId)}" } ?: ""),
                    Modifier.fillMaxWidth().background(Look.soft).padding(12.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                )
                if (timeline.upcoming.isNotEmpty()) Caps("Announced")
                timeline.upcoming.forEach { s -> s.items.forEachIndexed { i, it -> ReleaseRow(it, i == 0, today, lib, covers, m, open) } }
                if (timeline.noDate.isNotEmpty()) Caps("No date · checked daily")
                timeline.noDate.forEach { ReleaseRow(it, false, today, lib, covers, m, open) }
            }
        }
        lib.message?.let { Text(it, Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp).background(Look.raised).padding(horizontal = 16.dp, vertical = 12.dp)) }
      }
    }
}

@Composable
private fun ReleaseRow(item: ReleaseItem, showDate: Boolean, today: LocalDate, lib: LibraryModel, covers: CoverCache?, m: ReleasesModel, open: (Long) -> Unit) {
    val row = item.row
    val entry = lib.entries.firstOrNull { it.mediaId == item.series.anilistId }
    Row(
        Modifier.fillMaxWidth().clickable { open(item.series.anilistId) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.width(90.dp), horizontalAlignment = Alignment.End) {
            val d = row.date
            if (d != null && showDate) {
                Text(DAY.format(d), color = Look.quiet, fontSize = 12.sp)
                Text(monthDay(d, today), fontWeight = FontWeight.Bold, maxLines = 1)
                row.previousDate?.let { Text(monthDay(it, today), color = Look.quiet, fontSize = 12.sp, textDecoration = TextDecoration.LineThrough) }
            } else if (d == null) Text("–", color = Look.quiet)
        }
        Cover(covers, entry?.cover, Modifier.size(48.dp, 70.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(entry?.let { it.native ?: it.romaji ?: it.english } ?: item.series.jpTitle, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text("Vol. ${row.vol}", color = Look.quiet, maxLines = 1)
            }
            Text(stateLine(item, today), color = if (row.state == VolState.ON_SOURCES) Look.accent else Look.quiet, fontSize = 13.sp)
            if (item.behind > 0) Text("${item.behind} behind", color = Look.accent, fontSize = 12.sp)
            if (row.previousDate != null) Text("date changed", color = Look.accent, fontSize = 12.sp)
        }
        if (row.state == VolState.ON_SOURCES) Btn("Fetch", primary = true) { m.fetchVolume(item.series.anilistId, row.vol) }
    }
}

@Composable
fun AutoFetchSwitch(id: Long, m: ReleasesModel) {
    if (!m.watched(id)) return
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text("Auto-fetch", fontWeight = FontWeight.Bold)
            Text("fetch a new volume when a source has it", color = Look.quiet, fontSize = 13.sp)
        }
        Toggle(m.autoOn(id)) { m.setAuto(id, it) }
    }
}
