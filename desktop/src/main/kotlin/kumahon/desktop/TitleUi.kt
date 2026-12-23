package kumahon.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chimahon.anilist.AniListLibraryEntry
import chimahon.anilist.Cadence
import chimahon.anilist.PaceLogic
import chimahon.anilist.PaceState
import chimahon.anilist.Speed
import kotlinx.coroutines.delay
import eu.kanade.tachiyomi.data.coverage.Coverage
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

fun pretty(s: String?): String? = s?.lowercase()?.replace('_', ' ')?.replaceFirstChar { it.uppercase() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TitleScreen(t: PcTitle, lib: LibraryModel, covers: CoverCache?, pace: PcPace?, back: () -> Unit, fetch: TitleFetch? = null, links: (@Composable (Long) -> Unit)? = null, read: (Series, File) -> Unit) {
    val next = t.next()
    val onSources = t.entry?.let { e -> fetch?.sources?.of(e.mediaId) }.orEmpty()
        .filter { it.state == Coverage.State.FOUND }.maxOfOrNull { it.volumes.keys.maxOrNull() ?: 0 } ?: 0
    val cells = t.cells(onSources)
    val reading = pace?.reading?.titles?.collectAsState()?.value?.get(t.entry?.mediaId)
    val chapters = reading?.chapters == true
    val now = pace?.engine?.now?.collectAsState()?.value ?: System.currentTimeMillis()
    val paused = reading?.active(now)?.isNotEmpty() == true
    var editing by remember(t.entry?.mediaId) { mutableStateOf<PaceState?>(null) }
    var linking by remember { mutableStateOf(false) }
    var picked by remember(t.key) { mutableStateOf(emptySet<Int>()) }
    LaunchedEffect(t.entry?.mediaId, lib.token) { t.entry?.let { if (lib.token != null) lib.reload(it.mediaId) } }
    lib.message?.let { m -> LaunchedEffect(m) { delay(3000); if (lib.message == m) lib.message = null } }
    ProvideTextStyle(Look.base) {
        Box(Modifier.fillMaxSize().background(Look.page)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                Row(Modifier.clickable(onClick = back).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Ic("chevLeft", Look.quiet, 18)
                    Text("Back", color = Look.quiet)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Cover(covers, t.entry?.cover, Modifier.size(200.dp, 290.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(t.name, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(pretty(t.entry?.format), pretty(t.entry?.mediaStatus), t.total?.let { plural(it, "volume") }).joinToString(" · "), color = Look.quiet)
                        if (pace != null && t.entry != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Btn("Volumes", primary = !chapters) { pace.reading.mode(t.entry.mediaId, false) }
                                Btn("Chapters", primary = chapters) { pace.reading.mode(t.entry.mediaId, true) }
                            }
                            if (chapters) Text(reading.position ?: "Open Chapters on Android")
                        }
                        if (!paused && !chapters && next?.file != null && t.series != null) {
                            val p = t.place?.takeIf { it.volume == next.number.toDouble() }
                            Row(Modifier.padding(top = 8.dp)) {
                                Btn(if (p != null) "Resume · Vol. ${next.number} · p. ${p.page + 1}" else "Read Vol. ${next.number}", primary = true) { read(t.series, next.file) }
                            }
                        }
                        val e = t.entry
                        if (e == null) {
                            Text("This folder isn't linked to an AniList title yet.", color = Look.quiet)
                            if (t.series != null) Row { Btn("Link to AniList") { linking = true } }
                        } else if (lib.token != null) {
                            AniListPanel(t, e, lib, pace) { editing = it }
                        } else if (pace != null) {
                            PaceSection(e, pace) { editing = it }
                        }
                    }
                }
                if (!chapters) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(plural(cells.size, "volume"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("${t.here} on this PC", color = Look.quiet)
                    Legend()
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        cells.forEach { c ->
                            val fetchable = fetch != null && t.entry != null && c.file == null
                            VolumeTile(c, c.number in picked, c.file != null || fetchable) {
                                if (t.series != null && c.file != null) read(t.series, c.file)
                                else if (fetchable) picked = if (c.number in picked) picked - c.number else picked + c.number
                            }
                        }
                    }
                    if (fetch != null && t.entry != null) {
                        AutoFetchSwitch(t.entry.mediaId, fetch.releases)
                        FetchBar(t, picked, { picked = emptySet() }, fetch) { lib.message = it }
                        SourceBars(t, cells.size, fetch)
                    }
                    val others = t.others()
                    if (others.isNotEmpty() && t.series != null) {
                        Text("Other files", fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
                        others.forEach { f -> Text(volumeLabel(f), Modifier.fillMaxWidth().clickable { read(t.series, f) }.padding(vertical = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
                t.entry?.let { e -> links?.invoke(e.mediaId) }
            }
            lib.message?.let { Text(it, Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp).background(Look.raised).padding(horizontal = 16.dp, vertical = 12.dp)) }
            if (linking && t.series != null) LinkDialog(lib, t.series) { linking = false }
            if (t.entry != null && pace != null) editing?.let { initial ->
                CadenceDialog(initial, { pace.engine.setCadence(t.entry.mediaId, it, initial.needsSetup) }) { editing = null }
            }
        }
    }
}

@Composable
private fun Legend() = Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
    for ((tile, label) in listOf(Tile.READ to "Read", Tile.HERE to "On this PC", Tile.MISSING to "Not on this PC")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(14.dp).background(tileColor(tile)))
            Text(label, color = Look.quiet, fontSize = 13.sp)
        }
    }
}

private fun tileColor(t: Tile) = when (t) {
    Tile.READ -> Look.accent
    Tile.HERE -> Look.soft
    Tile.MISSING -> Look.panel
}

@Composable
private fun VolumeTile(c: Cell, selected: Boolean, enabled: Boolean, open: () -> Unit) {
    val ink = if (c.state == Tile.READ) Look.page else if (c.state == Tile.HERE) Look.text else Look.quiet.copy(alpha = 0.5f)
    Box(
        Modifier.size(72.dp).background(tileColor(c.state)).then(if (selected) Modifier.border(2.dp, Look.accent) else Modifier).clickable(enabled = enabled, onClick = open),
        contentAlignment = Alignment.Center,
    ) { Text("${c.number}", color = if (selected) Look.accent else ink, fontWeight = FontWeight.Bold, fontSize = 18.sp) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AniListPanel(t: PcTitle, e: AniListLibraryEntry, lib: LibraryModel, pace: PcPace?, changeCadence: (PaceState) -> Unit) {
    var draft by remember(e.mediaId, e.progressVolumes) { mutableStateOf(e.progressVolumes) }
    val max = t.total ?: maxOf(t.cells().size, e.progressVolumes + 1, 1)
    fun save(v: Int) { if (v != e.progressVolumes) lib.setVolumes(e.mediaId, v) }
    Column(Modifier.fillMaxWidth().background(Look.raised).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Caps("AniList")
        FlowRow { Shelf.entries.drop(1).forEach { s -> Opt(s.label, e.status in s.statuses) { if (e.status !in s.statuses) lib.setStatus(e.mediaId, s.statuses.first()) } } }
        Text("Vol. $draft on AniList" + (t.total?.let { " of $it" } ?: ""), fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Btn("−", Modifier.size(48.dp)) { draft = (draft - 1).coerceAtLeast(0); save(draft) }
            VolSlider(draft, max, { draft = it }, { save(draft) }, Modifier.weight(1f))
            Btn("+", Modifier.size(48.dp)) { draft = (draft + 1).let { v -> t.total?.let { v.coerceAtMost(it) } ?: v }; save(draft) }
        }
        Text("Saves when you let go", color = Look.quiet, fontSize = 12.sp)
        if (pace != null) PaceSection(e, pace, changeCadence)
    }
}

@Composable
internal fun PaceSection(e: AniListLibraryEntry, pace: PcPace, edit: (PaceState) -> Unit) {
    val all by pace.engine.all.collectAsState()
    val now by pace.engine.now.collectAsState()
    val s = all[e.mediaId] ?: PaceState()
    val c = s.cadence
    val locked = s.locked(now)
    val change = { if (!locked) edit(s) }
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Caps("Pace")
        PauseUndo(pace, e.mediaId)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Magazine pace", fontWeight = FontWeight.Bold)
                if (c == null) Text(PaceLogic.unset(e.mediaStatus, "Not set"), Modifier.clickable(enabled = !locked, onClick = change), color = Look.accent, fontSize = 13.sp)
                else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(listOfNotNull(c.label, s.magazine).joinToString(" · "), color = Look.quiet, fontSize = 13.sp)
                    if (!locked) Text("Change", Modifier.clickable(onClick = change), color = Look.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
            Toggle(s.on, Modifier.alpha(if (locked) 0.4f else 1f)) {
                if (s.needsSetup) change() else if (!locked) pace.engine.toggle(e.mediaId, it)
            }
        }
        val status = when {
            locked -> "Paused until ${PaceLogic.until(java.time.Instant.ofEpochMilli(s.expiry).atZone(java.time.ZoneId.systemDefault()))}"
            c != null && !c.ready -> "Choose a start date"
            s.on -> "Pause in the reader"
            else -> null
        }
        status?.let {
            if (!locked && c?.ready == false) Text(it, Modifier.clickable(onClick = change), color = Look.accent)
            else Text(it)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CadenceDialog(initial: PaceState, apply: (Cadence) -> Unit, close: () -> Unit) {
    val old = initial.cadence
    val guess = initial.guessDay
    var speed by remember { mutableStateOf(old?.speed ?: Speed.WEEKLY) }
    var twice by remember { mutableStateOf(old?.twice == true) }
    var day by remember { mutableStateOf(old?.day ?: guess.takeIf { it in 1..7 } ?: 1) }
    var day2 by remember { mutableStateOf(old?.day2?.takeIf { it in 1..31 } ?: ((old?.day ?: 1) + 14).let { if (it > 28) it - 28 else it }) }
    val today = remember { PaceLogic.firstReadingDate() }
    var second by remember(day) { mutableStateOf(PaceLogic.startsSecond(old, day, today)) }
    val first = LocalDate.ofEpochDay(PaceLogic.anchorFor(today, day))
    Overlay(close) {
        Column(Modifier.widthIn(max = 460.dp).background(Look.raised).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            FlowRow { (Speed.entries.map { it to false } + (Speed.MONTHLY to true)).forEach { (sp, tw) -> Opt(if (tw) Cadence.TWICE_LABEL else sp.label, sp == speed && tw == twice) { speed = sp; twice = tw; day = day.coerceIn(1, if (sp == Speed.MONTHLY) 31 else 7) } } }
            if (speed == Speed.MONTHLY) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Btn("−", Modifier.size(48.dp)) { day = (day - 1).coerceAtLeast(1) }
                    Text("Day $day", fontWeight = FontWeight.Bold)
                    Btn("+", Modifier.size(48.dp)) { day = (day + 1).coerceAtMost(31) }
                }
                if (twice) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Btn("−", Modifier.size(48.dp)) { day2 = (day2 - 1).coerceAtLeast(1) }
                    Text("Day $day2", fontWeight = FontWeight.Bold)
                    Btn("+", Modifier.size(48.dp)) { day2 = (day2 + 1).coerceAtMost(31) }
                }
            } else FlowRow { (1..7).forEach { d -> Opt(DayOfWeek.of(d).getDisplayName(TextStyle.SHORT, Locale.ENGLISH), d == day) { day = d } } }
            if (speed == Speed.BIWEEKLY) {
                Text("Next reading day", color = Look.quiet, fontSize = 13.sp)
                FlowRow { listOf(first, first.plusDays(7)).forEachIndexed { i, d -> Opt(d.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)), second == (i == 1)) { second = i == 1 } } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Btn(initial.saveLabel, Modifier.weight(1f), primary = true) { apply(PaceLogic.cadenceFor(old, speed, day, second, today, if (twice) day2 else 0)); close() }
                Btn("Cancel", Modifier.weight(1f), onClick = close)
            }
        }
    }
}
