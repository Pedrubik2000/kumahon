package eu.kanade.tachiyomi.ui.glass.title

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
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
import eu.kanade.tachiyomi.data.anilist.AniListLibrary
import eu.kanade.tachiyomi.data.pace.Cadence
import eu.kanade.tachiyomi.data.pace.Pace
import eu.kanade.tachiyomi.data.pace.PaceLogic
import eu.kanade.tachiyomi.data.pace.PaceState
import eu.kanade.tachiyomi.data.pace.Speed
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** The PACE section of the title page: the switch, the speed, the status, and the notes. [complete] = Finished on AniList and its last volume is in hand. */
@Composable
internal fun GlassPaceSection(mangaId: Long, entry: AniListLibrary.Entry, complete: Boolean) {
    val all by Pace.all.collectAsStateWithLifecycle()
    val s = all[mangaId] ?: PaceState()
    var change by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf(false) }
    LaunchedEffect(mangaId, entry.mediaId) { Pace.detect(mangaId, entry) }
    LaunchedEffect(mangaId, complete) { if (complete) Pace.completeIf(mangaId, true) }
    val c = s.cadence
    val locked = s.locked(System.currentTimeMillis())
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("PACE", color = Glass.secondary, fontSize = Glass.caption, letterSpacing = 1.4.sp, fontWeight = FontWeight.Medium)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Magazine pace", color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.SemiBold)
                if (c == null) {
                    Text("Speed not found · Set it", Modifier.clickable { change = true }, color = Glass.ice, fontSize = Glass.caption)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(listOfNotNull(c.speed.label, s.magazine).joinToString(" · "), Modifier.weight(1f, fill = false), color = Glass.secondary, fontSize = Glass.caption, maxLines = 2)
                        if (!locked) Text("Change", Modifier.clickable { change = true }, color = Glass.ice, fontSize = Glass.caption, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            val usable = c != null && !locked
            GlassToggle(s.on, { if (usable) Pace.toggle(mangaId, it) }, Modifier.alpha(if (usable) 1f else 0.4f))
        }
        val status = when {
            s.complete -> "Complete: pace off"
            locked -> "Paused until ${PaceLogic.until(Instant.ofEpochMilli(s.lockUntil).atZone(ZoneId.systemDefault()))}"
            s.on -> "Open · next chapter after you press +1"
            else -> null
        }
        if (status != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (locked) GlassIcon("lock", size = 16.dp, tint = Glass.secondary)
            Text(status, color = Glass.ink, fontSize = Glass.body)
        }
        Row(Modifier.fillMaxWidth().clickable { notes = true }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Chapter notes (${s.notes.size})", Modifier.weight(1f), color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.SemiBold)
            GlassIcon("chevRight", size = 18.dp, tint = Glass.secondary)
        }
    }
    if (notes) Dialog({ notes = false }, DialogProperties(usePlatformDefaultWidth = false)) { PaceNotes(mangaId) { notes = false } }
    if (change) {
        var speed by remember { mutableStateOf(c?.speed ?: Speed.WEEKLY) }
        var day by remember { mutableIntStateOf(c?.day ?: 1) }
        Dialog({ change = false }) {
            Column(Modifier.widthIn(max = 420.dp).background(Glass.raised).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Speed.entries.forEach { sp -> Pill(sp.label, { speed = sp; day = day.coerceIn(1, if (sp == Speed.MONTHLY) 31 else 7) }, primary = sp == speed, small = true, onRaised = true) }
                }
                if (speed == Speed.MONTHLY) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Pill("-", { day = (day - 1).coerceAtLeast(1) }, small = true, onRaised = true)
                        Text("Day $day", color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.Bold)
                        Pill("+", { day = (day + 1).coerceAtMost(31) }, small = true, onRaised = true)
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
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Pill("Save", { Pace.setCadence(mangaId, Cadence(speed, day)); change = false }, Modifier.weight(1f), primary = true, centered = true)
                    Pill("Cancel", { change = false }, Modifier.weight(1f), onRaised = true, centered = true)
                }
            }
        }
    }
}
