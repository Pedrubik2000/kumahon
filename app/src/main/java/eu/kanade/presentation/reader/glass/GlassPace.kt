package eu.kanade.presentation.reader.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassIcon
import eu.kanade.presentation.glass.Pill
import eu.kanade.tachiyomi.data.anilist.AniListLibrary
import eu.kanade.tachiyomi.data.pace.Pace
import eu.kanade.tachiyomi.data.pace.PaceLogic
import eu.kanade.tachiyomi.data.pace.PaceState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Instant
import java.time.ZoneId

class PlusOne(val chapter: Int, val prev: Int, val chapterId: Long, val volume: Int, val page: Int)

class PaceUi {
    var picker by mutableStateOf(false)
    var plus by mutableStateOf<PlusOne?>(null)
    var notes by mutableStateOf(false)
}

/** What the reader knows for the pace: the series, the AniList media it is linked to, and where the reader is (page = the lowest of a spread). */
class PaceCtx(
    val mangaId: Long,
    val mediaId: Long,
    val title: String,
    val chapterId: Long,
    val volume: Int?,
    val page: Int,
    val lastPage: Int,
    val backToMark: () -> Unit,
    val toast: (String) -> Unit,
)

private fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())

@Composable
private fun nowTicking(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

@Composable
private fun PaceCtx.state(): PaceState {
    val all by Pace.all.collectAsState()
    return all[mangaId] ?: PaceState()
}

@Composable
private fun PaceCtx.chapter(s: PaceState): Int {
    val entries by Injekt.get<AniListLibrary>().entries.collectAsState()
    return s.pending ?: entries.firstOrNull { it.mediaId == mediaId }?.progress ?: 0
}

/** The `Ch 47 v` chip and the `+1` block, at the left of the page bar. */
@Composable
fun PaceBar(ctx: PaceCtx, ui: PaceUi) {
    val s = ctx.state()
    val chapter = ctx.chapter(s)
    val scope = rememberCoroutineScope()
    val locked = s.locked(nowTicking())
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.height(28.dp).clickable { ui.picker = true },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text("Ch $chapter", color = Glass.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            GlassIcon("chevDown", size = 16.dp, tint = Glass.secondary)
        }
        Box(
            Modifier
                .height(28.dp)
                .background(Glass.soft)
                .clickable(enabled = !locked) {
                    scope.launch {
                        val prev = Pace.chapter(ctx.mangaId, Injekt.get<AniListLibrary>().get(ctx.mediaId))
                        val to = prev + 1
                        val sent = Pace.setChapter(ctx.mangaId, ctx.mediaId, to)
                        if (!sent) ctx.toast("Saved here, AniList later")
                        if (Pace.of(ctx.mangaId).let { it.on && it.cadence != null }) {
                            ui.plus = PlusOne(to, prev, ctx.chapterId, ctx.volume ?: 0, ctx.lastPage)
                        } else if (sent) {
                            ctx.toast("Chapter $to marked")
                        }
                    }
                }
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("+1", color = if (locked) Glass.secondary else Glass.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

/** The page that replaces the next page while the series is paused. */
@Composable
fun PaceBlock(ctx: PaceCtx, ui: PaceUi) {
    val s = ctx.state()
    val now = nowTicking()
    if (!PaceLogic.blocked(s, now, ctx.chapterId, ctx.volume, ctx.page)) return
    val c = s.cadence
    Box(Modifier.fillMaxSize().background(Glass.page).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}, contentAlignment = Alignment.Center) {
        Column(Modifier.padding(32.dp).widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Paused until ${PaceLogic.until(at(s.lockUntil))}", color = Glass.ink, fontSize = Glass.title, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(
                listOfNotNull("Magazine pace", s.magazine, c?.let { "new chapter ${it.phrase}" }).joinToString(" · "),
                color = Glass.secondary,
                fontSize = Glass.body,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Pill("Back to page ${s.markPage}", ctx.backToMark, small = true)
                Pill("Notes", { ui.notes = true }, icon = "notePencil", small = true)
            }
        }
    }
}

@Composable
private fun Scrim(modifier: Modifier = Modifier, alignment: Alignment = Alignment.Center, content: @Composable () -> Unit) {
    Box(
        modifier.fillMaxSize().background(Glass.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = alignment,
    ) { content() }
}

@Composable
private fun PaceField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, numeric: Boolean = false, align: TextAlign = TextAlign.Start) {
    Box(modifier.fillMaxWidth().background(Glass.soft2).padding(horizontal = 16.dp, vertical = 14.dp)) {
        if (value.isEmpty()) Text(placeholder, color = Glass.secondary, fontSize = Glass.body, maxLines = 1)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(fontFamily = Glass.font, color = Glass.ink, fontSize = Glass.label, textAlign = align, fontFeatureSettings = "tnum"),
            cursorBrush = SolidColor(Glass.ink),
            keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** The chapter picker, the `Chapter 48 done` sheet, the Undo band, the Previously card and All notes. */
@Composable
fun PaceSheets(ctx: PaceCtx, ui: PaceUi, menuVisible: Boolean) {
    val s = ctx.state()
    val chapter = ctx.chapter(s)
    val now = nowTicking()
    val scope = rememberCoroutineScope()

    if (ui.picker) {
        var value by remember { mutableIntStateOf(chapter) }
        Scrim {
            Column(Modifier.widthIn(max = 360.dp).fillMaxWidth().shadow(18.dp, RectangleShape).background(Glass.raised).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Set AniList chapter", color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("-", { value = (value - 1).coerceAtLeast(0) }, onRaised = true, centered = true, modifier = Modifier.widthIn(min = 56.dp))
                    PaceField(value.toString(), { value = it.filter(Char::isDigit).take(4).toIntOrNull() ?: 0 }, "", Modifier.weight(1f), numeric = true, align = TextAlign.Center)
                    Pill("+", { value = (value + 1).coerceAtMost(9999) }, onRaised = true, centered = true, modifier = Modifier.widthIn(min = 56.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Pill("Save", {
                        ui.picker = false
                        scope.launch { if (!Pace.setChapter(ctx.mangaId, ctx.mediaId, value)) ctx.toast("Saved here, AniList later") }
                    }, Modifier.weight(1f), primary = true, centered = true)
                    Pill("Cancel", { ui.picker = false }, Modifier.weight(1f), onRaised = true, centered = true)
                }
            }
        }
    }

    ui.plus?.let { p ->
        var text by remember(p) { mutableStateOf("") }
        val done = { note: String ->
            Pace.saveNote(ctx.mangaId, p.chapter, p.volume, note)
            Pace.lock(ctx.mangaId, p.chapterId, p.volume, p.page, p.prev)
            ui.plus = null
        }
        Scrim(alignment = Alignment.BottomCenter) {
            Column(
                Modifier.navigationBarsPadding().padding(bottom = 96.dp).widthIn(max = 420.dp).fillMaxWidth().background(Glass.panel).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Chapter ${p.chapter} done", color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.Bold)
                PaceField(text, { text = it }, "What happened? (optional)")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Pill("Save note", { done(text) }, Modifier.weight(1f), primary = true, centered = true)
                    Pill("Skip", { done("") }, Modifier.weight(1f), centered = true)
                }
            }
        }
    }

    val minutes = PaceLogic.undoMinutes(s.plusOneAt, now)
    if (ui.plus == null && s.locked(now) && minutes != null) {
        Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = if (menuVisible) 120.dp else 24.dp), contentAlignment = Alignment.BottomCenter) {
            Row(
                Modifier.widthIn(max = 420.dp).fillMaxWidth().background(Glass.panel).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassIcon("lock", size = 20.dp, tint = Glass.secondary)
                Column(Modifier.weight(1f)) {
                    Text("Paused until ${PaceLogic.until(at(s.lockUntil))}", color = Glass.ink, fontSize = Glass.body, fontWeight = FontWeight.Medium)
                    Text("Undo for $minutes min", color = Glass.secondary, fontSize = Glass.caption)
                }
                Text(
                    "Undo",
                    Modifier.clickable { scope.launch { Pace.undo(ctx.mangaId, ctx.mediaId) } }.padding(8.dp),
                    color = Glass.ice,
                    fontSize = Glass.body,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }

    if (s.previouslyDue(now) && ui.plus == null) {
        Scrim {
            Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().shadow(18.dp, RectangleShape).background(Glass.raised).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Previously in ${ctx.title}", color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.Bold)
                PaceLogic.recent(s.notes).forEach { (ch, text) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Ch $ch", color = Glass.ink, fontSize = Glass.body, fontWeight = FontWeight.Bold)
                        Text("· $text", color = if (text == "no note") Glass.secondary else Glass.ink, fontSize = Glass.body)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Pill("Continue reading", { Pace.previouslySeen(ctx.mangaId) }, Modifier.weight(1f), primary = true, centered = true)
                    Pill("All notes", { Pace.previouslySeen(ctx.mangaId); ui.notes = true }, Modifier.weight(1f), onRaised = true, centered = true)
                }
            }
        }
    }

    if (ui.notes) PaceNotes(ctx.mangaId) { ui.notes = false }
}

/** All notes: grouped by `Vol N`, each note editable in place. */
@Composable
fun PaceNotes(mangaId: Long, onClose: () -> Unit) {
    val all by Pace.all.collectAsState()
    val notes = (all[mangaId] ?: PaceState()).notes
    Scrim {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = 560.dp).padding(16.dp).shadow(18.dp, RectangleShape).background(Glass.raised).padding(20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("All notes", Modifier.weight(1f), color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.Bold)
                GlassIcon("close", size = 22.dp, modifier = Modifier.clickable(onClick = onClose))
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 12.dp)) {
                notes.groupBy { it.volume }.toSortedMap().forEach { (vol, list) ->
                    item(key = "v$vol") {
                        Text(if (vol > 0) "Vol $vol" else "Vol ?", color = Glass.secondary, fontSize = Glass.caption, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                    }
                    items(list.sortedBy { it.chapter }, key = { it.chapter }) { n ->
                        var text by remember(n.chapter) { mutableStateOf(n.text) }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Ch ${n.chapter}", color = Glass.ink, fontSize = Glass.body, fontWeight = FontWeight.Bold)
                            PaceField(text, { text = it; Pace.editNote(mangaId, n.chapter, it) }, "no note", Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}
