package eu.kanade.tachiyomi.ui.glass.title

import chimahon.anilist.AniListLibraryEntry
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassIcon
import eu.kanade.presentation.glass.GlassToggle
import eu.kanade.presentation.glass.Pill
import eu.kanade.presentation.reader.glass.PaceNotes
import eu.kanade.presentation.reader.glass.paceAt
import eu.kanade.presentation.reader.glass.rememberPaceNow
import eu.kanade.tachiyomi.data.anilist.AniListLibrary
import chimahon.anilist.Cadence
import eu.kanade.tachiyomi.data.pace.Pace
import chimahon.anilist.PaceLogic
import chimahon.anilist.PaceState
import chimahon.anilist.Speed
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun GlassPaceSection(entry: AniListLibraryEntry) {
    val key = entry.mediaId
    val all by Pace.all.collectAsStateWithLifecycle()
    val s = all[key] ?: PaceState()
    var editing by remember(key) { mutableStateOf<PaceState?>(null) }
    var notes by remember { mutableStateOf(false) }
    LaunchedEffect(key) {
        Pace.loaded.await()
        Pace.detect(key, entry)
        Pace.refreshNow()
    }
    val c = s.cadence
    val locked = s.locked(rememberPaceNow())
    val change = { if (!locked) editing = s }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("PACE", color = Glass.secondary, fontSize = Glass.caption, letterSpacing = 1.4.sp, fontWeight = FontWeight.Medium)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Magazine pace", color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.SemiBold)
                if (c == null) {
                    Text(PaceLogic.unset(entry.mediaStatus, "Speed not found"), Modifier.clickable(enabled = !locked, onClick = change), color = Glass.ice, fontSize = Glass.caption)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(listOfNotNull(c.label, s.magazine).joinToString(" · "), Modifier.weight(1f, fill = false), color = Glass.secondary, fontSize = Glass.caption, maxLines = 2)
                        if (!locked) Text("Change", Modifier.clickable(onClick = change), color = Glass.ice, fontSize = Glass.caption, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            GlassToggle(s.on, {
                if (s.needsSetup) change() else if (!locked) Pace.toggle(key, it)
            }, Modifier.alpha(if (locked) 0.4f else 1f))
        }
        s.undoable(rememberPaceNow()).forEach { pause ->
            Text("Undo pause " + (pause.limit.chapter?.let { "after Ch. $it" } ?: "at p. ${pause.limit.page}"),
                Modifier.clickable { Pace.reading.undo(key, pause) }.padding(vertical = 8.dp), color = Glass.ice)
        }
        val status = when {
            locked -> "Paused until ${PaceLogic.until(paceAt(s.expiry))}"
            c != null && !c.ready -> "Choose a start date"
            s.on -> "Pause in the reader"
            else -> null
        }
        if (status != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (locked) GlassIcon("lock", size = 16.dp, tint = Glass.secondary)
            if (!locked && c?.ready == false) Text(status, Modifier.clickable(onClick = change), color = Glass.ice, fontSize = Glass.body)
            else Text(status, color = Glass.ink, fontSize = Glass.body)
        }
        Row(Modifier.fillMaxWidth().clickable { notes = true }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Chapter notes (${s.notes.size})", Modifier.weight(1f), color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.SemiBold)
            GlassIcon("chevRight", size = 18.dp, tint = Glass.secondary)
        }
    }
    if (notes) Dialog({ notes = false }, DialogProperties(usePlatformDefaultWidth = false)) { PaceNotes(key, entry.mediaId) { notes = false } }
    editing?.let { initial ->
        val c = initial.cadence
        var speed by remember { mutableStateOf(c?.speed ?: Speed.WEEKLY) }
        var twice by remember { mutableStateOf(c?.twice == true) }
        var day by remember { mutableIntStateOf(c?.day ?: initial.guessDay.takeIf { it in 1..7 } ?: 1) }
        var day2 by remember { mutableIntStateOf(c?.day2?.takeIf { it in 1..31 } ?: ((c?.day ?: 1) + 14).let { if (it > 28) it - 28 else it }) }
        val today = remember { PaceLogic.firstReadingDate() }
        var second by remember(day) { mutableStateOf(PaceLogic.startsSecond(c, day, today)) }
        val first = LocalDate.ofEpochDay(PaceLogic.anchorFor(today, day))
        val dates = listOf(first, first.plusDays(7))
        Dialog({ editing = null }) {
            Column(Modifier.widthIn(max = 420.dp).background(Glass.raised).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (Speed.entries.map { it to false } + (Speed.MONTHLY to true)).chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { (sp, tw) ->
                                Pill(if (tw) Cadence.TWICE_LABEL else sp.label, { speed = sp; twice = tw; day = day.coerceIn(1, if (sp == Speed.MONTHLY) 31 else 7) }, primary = sp == speed && tw == twice, small = true, onRaised = true)
                            }
                        }
                    }
                }
                if (speed == Speed.MONTHLY) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Pill("-", { day = (day - 1).coerceAtLeast(1) }, small = true, onRaised = true)
                        Text("Day $day", color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.Bold)
                        Pill("+", { day = (day + 1).coerceAtMost(31) }, small = true, onRaised = true)
                    }
                    if (twice) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Pill("-", { day2 = (day2 - 1).coerceAtLeast(1) }, small = true, onRaised = true)
                            Text("Day $day2", color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.Bold)
                            Pill("+", { day2 = (day2 + 1).coerceAtMost(31) }, small = true, onRaised = true)
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1..4, 5..7).forEach { range ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                range.forEach { d -> Pill(DayOfWeek.of(d).getDisplayName(TextStyle.SHORT, Locale.ENGLISH), { day = d }, primary = d == day, small = true, onRaised = true) }
                            }
                        }
                    }
                }
                if (speed == Speed.BIWEEKLY) {
                    Text("Next reading day", color = Glass.secondary, fontSize = Glass.caption)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        dates.forEachIndexed { i, d ->
                            Pill(d.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)), { second = i == 1 }, primary = second == (i == 1), small = true, onRaised = true)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Pill(initial.saveLabel, {
                        Pace.setCadence(key, PaceLogic.cadenceFor(c, speed, day, second, today, if (twice) day2 else 0), initial.needsSetup)
                        editing = null
                    }, Modifier.weight(if (initial.needsSetup) 1.6f else 1f), primary = true, centered = true)
                    Pill("Cancel", { editing = null }, Modifier.weight(1f), onRaised = true, centered = true)
                }
            }
        }
    }
}
