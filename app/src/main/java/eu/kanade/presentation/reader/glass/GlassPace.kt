package eu.kanade.presentation.reader.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import eu.kanade.tachiyomi.util.system.openInBrowser
import chimahon.anilist.ChapterTalk
import chimahon.anilist.PaceLogic
import chimahon.anilist.PaceState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Instant
import java.time.ZoneId

class PaceUi {
    var picker by mutableStateOf(false)
    var noting by mutableStateOf(false)
    var notes by mutableStateOf(false)
    var noted by mutableStateOf<Int?>(null)
    var noteSaved by mutableStateOf(false)
}

class PaceCtx(
    val key: Long,
    val mangaId: Long,
    val mediaId: Long?,
    val title: String,
    val chapterId: Long,
    val volume: Int?,
    val page: Int,
    val lastPage: Int,
    val order: Int,
    val stopped: Boolean,
    val backToMark: () -> Unit,
    val toast: (String) -> Unit,
)

fun paceAt(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())

@Composable
fun rememberPaceNow(): Long {
    val now by Pace.now.collectAsState()
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) Pace.refreshNow() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return now
}

@Composable
private fun PaceCtx.state(): PaceState {
    val all by Pace.all.collectAsState()
    return all[key] ?: PaceState()
}

@Composable
private fun PaceCtx.chapter(s: PaceState): Int {
    val entries by Injekt.get<AniListLibrary>().entries.collectAsState()
    return s.pending ?: entries.firstOrNull { it.mediaId == mediaId }?.progress ?: 0
}

@Composable
fun PaceBar(ctx: PaceCtx, ui: PaceUi) {
    val media = ctx.mediaId ?: return
    val s = ctx.state()
    val chapter = ctx.chapter(s)
    val sending by Pace.sending.collectAsState()
    val off = s.locked(rememberPaceNow()) || ctx.key in sending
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
                .clickable(enabled = !off) {
                    if (Pace.press(ctx.key, ctx.mangaId, media, ctx.chapterId, ctx.volume ?: 0, ctx.order, ctx.lastPage) { it?.let(ctx.toast) } &&
                        Pace.of(ctx.key).locked(System.currentTimeMillis())
                    ) {
                        ui.noting = true
                    }
                }
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("+1", color = if (off) Glass.secondary else Glass.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
fun rememberPaceTalk(ctx: PaceCtx): ChapterTalk? = rememberTalk(ctx.mediaId, ctx.chapter(ctx.state()))

@Composable
fun PaceTalk(talk: ChapterTalk) {
    val context = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Reddit" to talk.reddit, "MangaDex" to talk.mangaDex).forEach { (label, url) ->
            Box(Modifier.height(28.dp).background(Glass.soft).clickable { context.openInBrowser(url) }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(label, color = Glass.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

@Composable
fun PaceBlock(ctx: PaceCtx, ui: PaceUi) {
    val s = ctx.state()
    val now = rememberPaceNow()
    if (!s.locked(now) || !(ctx.stopped || PaceLogic.blocked(s, now, ctx.chapterId, ctx.volume, ctx.order, ctx.mangaId, ctx.page))) return
    val c = s.cadence
    Box(Modifier.fillMaxSize().background(Glass.page).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}, contentAlignment = Alignment.Center) {
        Column(Modifier.padding(32.dp).widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Paused until ${PaceLogic.until(paceAt(s.lockUntil))}", color = Glass.ink, fontSize = Glass.title, lineHeight = Glass.titleLine, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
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
private fun rememberTalk(mediaId: Long?, chapter: Int): ChapterTalk? {
    val entries by Injekt.get<AniListLibrary>().entries.collectAsState()
    return remember(entries, mediaId, chapter) {
        entries.firstOrNull { it.mediaId == mediaId }?.let { ChapterTalk.of(it.english, it.romaji, chapter) }
    }
}

@Composable
private fun TalkPills(talk: ChapterTalk, onRaised: Boolean = false) {
    val context = LocalContext.current
    Pill("Reddit", { context.openInBrowser(talk.reddit) }, small = true, onRaised = onRaised)
    Pill("MangaDex", { context.openInBrowser(talk.mangaDex) }, small = true, onRaised = onRaised)
}

@Composable
private fun Scrim(modifier: Modifier = Modifier, alignment: Alignment = Alignment.Center, content: @Composable () -> Unit) {
    Box(
        modifier.fillMaxSize().background(Glass.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}.imePadding(),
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

@Composable
fun PaceSheets(ctx: PaceCtx, ui: PaceUi, menuVisible: Boolean) {
    val s = ctx.state()
    val chapter = ctx.chapter(s)
    val now = rememberPaceNow()

    val media = ctx.mediaId
    if (ui.picker && media != null) {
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
                        Pace.setChapter(ctx.key, media, value) { it?.let(ctx.toast) }
                    }, Modifier.weight(1f), primary = true, centered = true)
                    Pill("Cancel", { ui.picker = false }, Modifier.weight(1f), onRaised = true, centered = true)
                }
            }
        }
    }

    if (ui.noting && s.locked(now)) {
        var text by remember(s.chapterDone) { mutableStateOf("") }
        val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        Scrim(alignment = Alignment.BottomCenter) {
            Column(
                Modifier.navigationBarsPadding().padding(bottom = if (typing) 12.dp else 96.dp).widthIn(max = 420.dp).fillMaxWidth().background(Glass.panel).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Chapter ${s.chapterDone} done", color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.Bold)
                PaceField(text, { text = it }, "What happened? (optional)")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Pill("Save note", { Pace.saveNote(ctx.key, text); ui.noteSaved = true; ui.noted = s.chapterDone; ui.noting = false }, Modifier.weight(1f), primary = true, centered = true)
                    Pill("Skip", { ui.noteSaved = false; ui.noted = s.chapterDone; ui.noting = false }, Modifier.weight(1f), centered = true)
                }
            }
        }
    }

    val noted = ui.noted
    val talk = rememberTalk(ctx.mediaId, noted ?: 0)
    if (noted != null && talk != null) {
        Scrim(alignment = Alignment.BottomCenter) {
            Column(
                Modifier.navigationBarsPadding().padding(bottom = 96.dp).widthIn(max = 420.dp).fillMaxWidth().background(Glass.panel).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(if (ui.noteSaved) "Chapter $noted note saved" else "Chapter $noted done", color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.Bold)
                Text("See what others said about this chapter", color = Glass.secondary, fontSize = Glass.body)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TalkPills(talk)
                    Spacer(Modifier.weight(1f))
                    Pill("Done", { ui.noted = null }, small = true)
                }
            }
        }
    }

    val minutes = PaceLogic.undoMinutes(s.plusOneAt, now)
    if (!ui.noting && (noted == null || talk == null) && s.locked(now) && minutes != null) {
        Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = if (menuVisible) 120.dp else 24.dp), contentAlignment = Alignment.BottomCenter) {
            Row(
                Modifier.widthIn(max = 420.dp).fillMaxWidth().background(Glass.panel).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassIcon("lock", size = 20.dp, tint = Glass.secondary)
                Column(Modifier.weight(1f)) {
                    Text("Paused until ${PaceLogic.until(paceAt(s.lockUntil))}", color = Glass.ink, fontSize = Glass.body, fontWeight = FontWeight.Medium)
                    Text("Undo for $minutes min", color = Glass.secondary, fontSize = Glass.caption)
                }
                val sending by Pace.sending.collectAsState()
                val busy = ctx.key in sending
                Text(
                    "Undo",
                    Modifier.clickable(enabled = !busy) { Pace.undo(ctx.key, media) }.padding(8.dp),
                    color = if (busy) Glass.secondary else Glass.ice,
                    fontSize = Glass.body,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }

    if (s.previouslyDue(now) && !ui.noting) {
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
                    Pill("Continue reading", { Pace.previouslySeen(ctx.key) }, Modifier.weight(1f), primary = true, centered = true)
                    Pill("All notes", { Pace.previouslySeen(ctx.key); ui.notes = true }, Modifier.weight(1f), onRaised = true, centered = true)
                }
            }
        }
    }

    if (ui.notes) PaceNotes(ctx.key, ctx.mediaId) { ui.notes = false }
}

@Composable
fun PaceNotes(key: Long, mediaId: Long?, onClose: () -> Unit) {
    val all by Pace.all.collectAsState()
    val notes = (all[key] ?: PaceState()).notes
    Scrim {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = 560.dp).padding(16.dp).shadow(18.dp, RectangleShape).background(Glass.raised).padding(20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("All notes", Modifier.weight(1f), color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.Bold)
                GlassIcon("close", size = 22.dp, modifier = Modifier.clickable(onClick = onClose))
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(top = 12.dp)) {
                notes.groupBy { it.volume }.toSortedMap().forEach { (vol, list) ->
                    if (vol > 0) {
                        item(key = "v$vol") {
                            Text("Vol $vol", color = Glass.secondary, fontSize = Glass.caption, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                    items(list.sortedBy { it.chapter }, key = { it.chapter }) { n ->
                        var text by remember(n.chapter) { mutableStateOf(n.text) }
                        val talk = rememberTalk(mediaId, n.chapter)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("Ch ${n.chapter}", color = Glass.ink, fontSize = Glass.body, fontWeight = FontWeight.Bold)
                                PaceField(text, { text = it; Pace.editNote(key, n.chapter, it) }, "no note", Modifier.weight(1f))
                            }
                            if (talk != null) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) { TalkPills(talk, onRaised = true) }
                            }
                        }
                    }
                }
            }
        }
    }
}
