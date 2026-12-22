package kumahon.desktop

import kotlinx.coroutines.launch

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chimahon.anilist.PaceLogic
import chimahon.anilist.PaceState
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId

class PaceUi {
    var picker by mutableStateOf(false)
    var noting by mutableStateOf(false)
    var notes by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    val typing get() = picker || noting || notes
    fun close() { picker = false; noting = false; notes = false }
}

private val scrim = Color.Black.copy(alpha = 0.6f)

private fun paceAt(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())

@Composable
private fun PaceLink.state(): PaceState {
    val all by pace.engine.all.collectAsState()
    return all[mediaId] ?: PaceState()
}

private fun PaceLink.chapter(s: PaceState) = s.pending ?: pace.progress[mediaId] ?: 0

@Composable
private fun PaceButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true) =
    Box(
        modifier.height(40.dp).alpha(if (enabled) 1f else 0.4f).background(if (primary) Look.accent else Look.softOnRaised).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (primary) Look.page else Look.text, fontWeight = FontWeight.Bold, maxLines = 1) }

@Composable
private fun Scrim(alignment: Alignment = Alignment.Center, content: @Composable () -> Unit) =
    Box(Modifier.fillMaxSize().background(scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}, contentAlignment = alignment) { content() }

@Composable
private fun PaceField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) =
    Box(modifier.fillMaxWidth().background(Look.softOnRaised).padding(horizontal = 16.dp, vertical = 12.dp)) {
        if (value.isEmpty()) Text(placeholder, color = Look.quiet, maxLines = 1)
        BasicTextField(value, onChange, singleLine = true, textStyle = Look.base.copy(textAlign = align, fontSize = 16.sp), cursorBrush = SolidColor(Look.text), modifier = Modifier.fillMaxWidth())
    }

@Composable
fun PauseUndo(pace: PcPace, id: Long) {
    val all by pace.engine.all.collectAsState()
    val now by pace.engine.now.collectAsState()
    all[id]?.undoable(now)?.forEach { p ->
        Text("Undo pause " + (p.limit.chapter?.let { "after Ch. $it" } ?: "at p. ${p.limit.page}"),
            Modifier.clickable { pace.reading.undo(id, p) }.padding(8.dp), color = Look.accent)
    }
}

@Composable
fun PaceBar(link: PaceLink, ui: PaceUi, pages: Pages, lastPage: Int) {
    val s = link.state()
    val now by link.pace.engine.now.collectAsState()
    val sending by link.pace.engine.sending.collectAsState()
    val loaded by produceState(link.pace.engine.loaded.isCompleted) { link.pace.engine.loaded.await(); value = true }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    PauseUndo(link.pace, link.mediaId)
    val off = !loaded || s.locked(now) || link.mediaId in sending
    Row(Modifier.height(48.dp).clickable { ui.picker = true }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Ch ${link.chapter(s)}", fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Ic("chevDown", Look.text, 16)
    }
    Box(
        Modifier.padding(start = 4.dp).height(40.dp).alpha(if (off) 0.4f else 1f).background(Look.soft)
            .clickable(enabled = !off) {
                val id = link.mediaId
                if (s.on && s.cadence?.ready == true && link.volume != null) {
                    scope.launch(kotlinx.coroutines.Dispatchers.IO) { link.pause(pages, lastPage) }
                } else link.pace.engine.step(id, id, 1) { it?.let { m -> ui.message = m } }
            }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(if (s.on && link.volume != null) "Pause" else "+1", fontWeight = FontWeight.Bold) }
}

@Composable
fun PaceBlock(link: PaceLink, ui: PaceUi, page: Int, goTo: (Int) -> Unit, leave: () -> Unit) {
    val s = link.state()
    val now by link.pace.engine.now.collectAsState()
    val v = link.volume
    if (!s.locked(now) || !PaceLogic.blocked(s, now, (v ?: -1).toLong(), v, v ?: -1, link.mediaId, page)) return
    val c = s.cadence
    Box(Modifier.fillMaxSize().background(Look.page).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}, contentAlignment = Alignment.Center) {
        Column(Modifier.padding(32.dp).widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Paused until ${PaceLogic.until(paceAt(s.lockUntil))}", fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(listOfNotNull("Magazine pace", s.magazine, c?.let { "new chapter ${it.phrase}" }).joinToString(" · "), color = Look.quiet, textAlign = TextAlign.Center)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PaceButton("Back to page ${s.markPage}", { if (s.markVolume == (v ?: 0)) goTo(s.markPage - 1) else leave() })
                PaceButton("Notes", { ui.notes = true })
            }
        }
    }
}

@Composable
fun PaceSheets(link: PaceLink, ui: PaceUi, title: String) {
    val s = link.state()
    val now by link.pace.engine.now.collectAsState()
    val sending by link.pace.engine.sending.collectAsState()
    val engine = link.pace.engine
    val id = link.mediaId

    if (ui.picker) {
        val chapter = link.chapter(s)
        var value by remember { mutableStateOf(chapter) }
        Scrim {
            Column(Modifier.widthIn(max = 360.dp).fillMaxWidth().background(Look.raised).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Set AniList chapter", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PaceButton("-", { value = (value - 1).coerceAtLeast(0) })
                    PaceField(value.toString(), { value = it.filter(Char::isDigit).take(4).toIntOrNull() ?: 0 }, "", Modifier.weight(1f), TextAlign.Center)
                    PaceButton("+", { value = (value + 1).coerceAtMost(9999) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PaceButton("Save", { ui.picker = false; engine.setChapter(id, id, value) { it?.let { m -> ui.message = m } } }, Modifier.weight(1f), primary = true)
                    PaceButton("Cancel", { ui.picker = false }, Modifier.weight(1f))
                }
            }
        }
    }

    if (ui.noting && s.locked(now)) {
        var text by remember(s.chapterDone) { mutableStateOf("") }
        Scrim(Alignment.BottomCenter) {
            Column(Modifier.padding(bottom = 24.dp).widthIn(max = 420.dp).fillMaxWidth().background(Look.raised).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Chapter ${s.chapterDone} done", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                PaceField(text, { text = it }, "What happened? (optional)")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PaceButton("Save note", { engine.saveNote(id, text); ui.noting = false }, Modifier.weight(1f), primary = true)
                    PaceButton("Skip", { ui.noting = false }, Modifier.weight(1f))
                }
            }
        }
    }

    val minutes = PaceLogic.undoMinutes(s.plusOneAt, now)
    if (!ui.noting && s.locked(now) && minutes != null) {
        Box(Modifier.fillMaxSize().padding(bottom = 24.dp), contentAlignment = Alignment.BottomCenter) {
            Row(Modifier.widthIn(max = 420.dp).fillMaxWidth().background(Look.raised).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Ic("lock", Look.quiet)
                Column(Modifier.weight(1f)) {
                    Text("Paused until ${PaceLogic.until(paceAt(s.lockUntil))}", fontWeight = FontWeight.Bold)
                    Text("Undo for $minutes min", color = Look.quiet, fontSize = 13.sp)
                }
                val busy = id in sending
                Text("Undo", Modifier.clickable(enabled = !busy) { engine.undo(id, id) }.padding(8.dp), color = if (busy) Look.quiet else Look.accent, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (s.previouslyDue(now) && !ui.noting) {
        Scrim {
            Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().background(Look.raised).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Previously in $title", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                PaceLogic.recent(s.notes).forEach { (ch, text) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Ch $ch", fontWeight = FontWeight.Bold)
                        Text("· $text", color = if (text == "no note") Look.quiet else Look.text)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PaceButton("Continue reading", { engine.previouslySeen(id) }, Modifier.weight(1f), primary = true)
                    PaceButton("All notes", { engine.previouslySeen(id); ui.notes = true }, Modifier.weight(1f))
                }
            }
        }
    }

    if (ui.notes) PaceNotes(link, s) { ui.notes = false }

    ui.message?.let { m ->
        LaunchedEffect(m) { delay(3000); if (ui.message == m) ui.message = null }
        Box(Modifier.fillMaxSize().padding(bottom = 24.dp), contentAlignment = Alignment.BottomCenter) {
            Text(m, Modifier.background(Look.raised).padding(horizontal = 16.dp, vertical = 12.dp))
        }
    }
}

@Composable
private fun PaceNotes(link: PaceLink, s: PaceState, onClose: () -> Unit) {
    Scrim {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = 560.dp).padding(16.dp).background(Look.raised).padding(20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("All notes", Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Box(Modifier.clickable(onClick = onClose).padding(4.dp)) { Ic("close", Look.text, 22) }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 12.dp)) {
                s.notes.groupBy { it.volume }.toSortedMap().forEach { (vol, list) ->
                    if (vol > 0) item(key = "v$vol") { Text("Vol $vol", color = Look.quiet, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp)) }
                    items(list.sortedBy { it.chapter }, key = { it.chapter }) { n ->
                        var text by remember(n.chapter) { mutableStateOf(n.text) }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Ch ${n.chapter}", fontWeight = FontWeight.Bold)
                            PaceField(text, { text = it; link.pace.engine.editNote(link.mediaId, n.chapter, it) }, "no note", Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PaceLink?.paused(page: Int): Boolean {
    if (this == null) return false
    val s = state()
    val now by pace.engine.now.collectAsState()
    return s.previouslyDue(now) || PaceLogic.blocked(s, now, (volume ?: -1).toLong(), volume, volume ?: -1, mediaId, page)
}
