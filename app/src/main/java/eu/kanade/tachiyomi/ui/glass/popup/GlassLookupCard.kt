package eu.kanade.tachiyomi.ui.glass.popup

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chimahon.LookupResult
import chimahon.ocr.KumapieColours
import chimahon.srs.Cards
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassChip
import eu.kanade.presentation.glass.GlassIcon
import eu.kanade.presentation.glass.GlassRoundButton
import eu.kanade.presentation.glass.Pill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** What the popup knows of the looked-up word: its colour state, whether it is marked known, and (when kumahon has its card) the card with its answer intervals. */
internal class PopupWordState(val state: String, val marked: Boolean, val preview: Cards.Preview?, val newLabels: List<String>? = null)

private fun readWordState(context: android.content.Context, word: String, reading: String, matched: String): PopupWordState {
    val body = JSONObject().put("action", "state").put("word", word).put("reading", reading).put("text", matched)
    val answer = runCatching { JSONObject(KumapieColours.callOwn(context, body.toString())) }.getOrNull()
    val state = PopupLogic.stateName(answer?.optString("state"))
    val preview = if (state == "u") null else runCatching { Cards.preview(context, word, reading, text = matched) }.getOrNull()
    // blue without a card here = mined on another device (this word, this reading: not a homograph's card): the first rating makes
    // the card, these are its intervals. Green never comes from another device: only an own card is due.
    val newLabels = if (preview == null && state == "b") runCatching { Cards.newLabels(context).takeIf { Cards.cardedElsewhere(context, word, reading) } }.getOrNull() else null
    return PopupWordState(state, answer?.optBoolean("marked") ?: false, preview, newLabels)
}

internal fun stateColour(state: String?): Color = when (state) {
    "u" -> Glass.red
    "d" -> Glass.green
    "b" -> Glass.blue
    else -> Glass.ink
}

/**
 * Reader lookup popup, option D "Thumb bar": headword (coloured by the word's state, furigana), pitch, status line, dictionary
 * jump chips, then [content] (the native dictionary entries) and the actions at the bottom. The popup acts on [onPress] (audio, mine, open card)
 * and the entries scroll on [onStep] / [onJump].
 */
@Composable
internal fun GlassLookupCard(
    result: LookupResult?,
    fallbackTitle: String,
    existingExpressions: Set<String>,
    /** "audio", "mine" or "open" for the first entry (the popup acts: its Mine is performAnkiLookup). */
    onPress: (String) -> Unit,
    onStep: (Int) -> Unit,
    onJump: (String) -> Unit,
    showPitchDiagram: Boolean,
    showPitchNumber: Boolean,
    showPitchText: Boolean,
    audioEnabled: Boolean,
    arrowsEnabled: Boolean,
    ankiEnabled: Boolean,
    phone: Boolean,
    /** Not null = draw the native quick card over the page (the Column below stays composed, invisible, so the WebView keeps rendering for Mine, audio and the full view). */
    quick: QuickModel? = null,
    /** The dictionary media the page loaded ("dict\u0000path" to data URI): the character card's face. */
    quickMedia: Map<String, String> = emptyMap(),
    /** The height (px) the quick card needs: the popup shrinks to it. */
    onQuickHeight: (Int) -> Unit = {},
    /** The tallest the quick card may be (the popup's limit less its chrome): taller meanings scroll. */
    quickMaxHeight: androidx.compose.ui.unit.Dp = 480.dp,
    onOpenFull: () -> Unit = {},
    /** The folded alternatives of the quick card and the one picked (its expression names the Add button). */
    alts: QuickAlts? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // a card with no entry (quick.note) is about the tapped text itself
    val bare = quick?.takeIf { it.note != null }
    val expression = result?.term?.expression ?: bare?.expression.orEmpty()
    val reading = result?.term?.reading ?: bare?.reading.orEmpty()
    val matched = result?.matched ?: bare?.matched.orEmpty()
    val added = expression.isNotEmpty() && expression in existingExpressions
    // Word card A: the Add button turns to "Added · Undo" at the press and stays so while this popup is open (the card appears under it).
    val mineKey = WordMine.key(expression, reading)
    val mineStatus = WordMine.state[mineKey]
    var addedHere by remember(expression, reading) { mutableStateOf(false) }

    var tick by remember { mutableIntStateOf(0) }
    var word by remember(expression, reading) { mutableStateOf<PopupWordState?>(null) }
    LaunchedEffect(added) {
        if (added) {
                kotlinx.coroutines.delay(1500) // the own card of a just mined word is made in the background
            tick++
        }
    }
    LaunchedEffect(expression, reading, added, tick) {
        if (expression.isNotEmpty()) word = withContext(Dispatchers.IO) { readWordState(context, expression, reading, matched) }
    }
    // a rating answered in this popup: its label and the token Undo needs
    var answered by remember(expression, reading) { mutableStateOf<Pair<String, String>?>(null) }
    var note by remember(expression, reading) { mutableStateOf<String?>(null) }
    val shownAt = remember(expression, reading) { SystemClock.elapsedRealtime() }
    val once = remember(expression, reading) { RateOnce() }

    // loading (word == null): no state shown yet, no bar. Loaded: the state is the page's colour. The card exists only when kumahon's own
    // store has it (preview); without one a new or known word gets Mark known + Mine, and a word mined on another device (blue, with
    // newLabels) gets the rating buttons too: its first rating makes the card here (Pedro, 2026-11-28).
    val hasCard = word?.preview != null
    val makesCard = !hasCard && word?.newLabels != null
    val state = word?.state
    val bar = if (state == null || !(hasCard || makesCard) || (addedHere && (mineStatus == WordMine.S.PENDING || mineStatus == WordMine.S.DONE))) PopupLogic.Bar.MINE else PopupLogic.bar(state, hasCard)
    var dictionary by remember(expression) { mutableIntStateOf(0) }

    fun press(which: String) = onPress(which)
    fun step(delta: Int) = onStep(delta)
    fun add() {
        val live = WordMine.state[mineKey] // not the composed one: a second fast tap comes before the recomposition
        if (live == WordMine.S.PENDING || live == WordMine.S.DONE) return // a second tap on + is ignored
        addedHere = true
        press("mine")
    }
    fun unmine() {
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            val removed = withContext(kotlinx.coroutines.NonCancellable) { WordMine.undo(context, mineKey) }
            if (removed != null) android.widget.Toast.makeText(context, if (removed) "Card removed" else "Could not undo", android.widget.Toast.LENGTH_SHORT).show()
            tick++
        }
    }
    fun mark() {
        val known = word?.marked != true
        scope.launch {
            val answer = withContext(Dispatchers.IO) {
                KumapieColours.callOwn(context, JSONObject().put("action", "mark").put("word", expression).put("reading", reading).put("text", matched).put("known", known).toString())
            }
            val marked = runCatching { JSONObject(answer).getBoolean("marked") }.getOrNull()
            if (marked != null) word = word?.let { PopupWordState(it.state, marked, it.preview, it.newLabels) } ?: PopupWordState("u", marked, null)
            tick++
        }
    }
    // Instant: "Answered" shows at the press; the write runs in the background under PopupRating.lock (ratings and Undo one at a time).
    // Undo waits for the rating's token; a failed write puts the buttons back with a short note.
    var pendingToken by remember(expression, reading) { mutableStateOf<kotlinx.coroutines.CompletableDeferred<String?>?>(null) }
    fun rate(ease: Int) {
        if (answered != null || !once.begin()) return // one rating per word per popup open: a double tap is ignored
        val t0 = SystemClock.elapsedRealtime()
        val ms = t0 - shownAt
        val done = kotlinx.coroutines.CompletableDeferred<String?>()
        pendingToken = done
        answered = PopupLogic.RATINGS[ease - 1] to ""; note = null
        KumapieColours.paintNow(expression, matched, "k") // the word on the page turns white at once; the real colour follows the write
        android.util.Log.i("KumahonTiming", "rate timing ${SystemClock.elapsedRealtime() - t0} ms (answer shown)")
        // NonCancellable: closing the popup must not lose a rating already shown as answered
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            val token = withContext(kotlinx.coroutines.NonCancellable) {
                PopupRating.lock.withLock {
                    withContext(Dispatchers.IO) { runCatching { PopupRating.ratePopupCard(context, expression, reading, ease, ms, matched, if (makesCard && result != null) chimahon.anki.AnkiCardCreator.plainMeaning(result) else null) }.onFailure { android.util.Log.w("GlassLookupCard", "rating failed: $it") }.getOrNull() }
                }
            }
            android.util.Log.i("KumahonTiming", "rate timing ${SystemClock.elapsedRealtime() - t0} ms (written, ok=${token != null})")
            done.complete(token)
            if (token == null) KumapieColours.clear() // the page's colours from the store, whatever this popup shows now
            if (pendingToken !== done) return@launch // an Undo took this rating meanwhile: it owns the state
            if (token != null) { answered = PopupLogic.RATINGS[ease - 1] to token; tick++ } else { answered = null; pendingToken = null; once.fail(); note = "The rating was not saved." }
        }
    }
    var undoing by remember(expression, reading) { mutableStateOf(false) }
    fun undo() {
        val (label, token) = answered ?: return
        val pending = pendingToken ?: return
        if (undoing) return
        undoing = true
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            val real = withContext(kotlinx.coroutines.NonCancellable) { token.ifEmpty { pending.await() } } // null: the rating failed, the buttons are back
            if (real == null) { undoing = false; return@launch }
            val undone = withContext(kotlinx.coroutines.NonCancellable) {
                PopupRating.lock.withLock {
                    withContext(Dispatchers.IO) { runCatching { PopupRating.undoPopupCard(context, real) }.onFailure { android.util.Log.w("GlassLookupCard", "undo failed: $it") }.getOrDefault(false) }
                }
            }
            if (pendingToken === pending) {
                if (undone) { answered = null; pendingToken = null; once.reset(); tick++ } else { answered = label to real; note = "Undo did not work." }
            }
            undoing = false
        }
    }

    // the popup takes its text style from the reader (a serif): the card speaks the look's Inter, Japanese falls back to the system face
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalTextStyle provides androidx.compose.material3.LocalTextStyle.current.merge(androidx.compose.ui.text.TextStyle(fontFamily = eu.kanade.presentation.glass.Glass.font))) {
    Box(Modifier.fillMaxWidth()) {
    Column(Modifier.fillMaxWidth().then(if (quick != null) Modifier.alpha(0f) else Modifier)) {
        // ── header ──
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    val pieces = if (result == null) listOf(fallbackTitle to "") else kumahub.glossary.Reading.furigana(expression.ifEmpty { matched }, reading)
                    for ((text, ruby) in pieces) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(ruby.ifEmpty { " " }, color = Glass.secondary, fontSize = Glass.caption, maxLines = 1)
                            Text(text, color = stateColour(state), fontSize = if (phone) Glass.title else Glass.hero, fontWeight = FontWeight.Bold, maxLines = 1, lineHeight = if (phone) 36.sp else 44.sp)
                        }
                    }
                }
                if (result != null) {
                    PitchRows(reading, result, showPitchDiagram, showPitchNumber, showPitchText)
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(8.dp).clip(RectangleShape).background(stateColour(state)))
                        val p = word?.preview?.card
                        Text(
                            note ?: if (state == null) "" else PopupLogic.statusLine(state, p?.created, p?.due, System.currentTimeMillis()),
                            color = Glass.secondary, fontSize = Glass.body, maxLines = 2,
                        )
                    }
                }
            }
            // Mark known also for a word mined elsewhere (rating buttons, no card here yet): else the popup has no way to mark it
            if (hasCard || makesCard) GlassRoundButton("check", ::mark, outlined = true, description = "Marked known", tint = if (word?.marked == true) Glass.green else null)
            if (hasCard) {
                val openable = ankiEnabled && added
                Box(
                    Modifier.size(Glass.button).clip(RectangleShape).background(Glass.soft2).clickable(enabled = openable) { press("open") },
                    contentAlignment = Alignment.Center,
                ) { GlassIcon("cards", size = 22.dp, tint = Glass.blue, contentDescription = "Card") }
            }
            if (audioEnabled && result != null) GlassRoundButton("speaker", { press("audio") }, Modifier.size(56.dp), outlined = true, description = "Play audio", iconSize = 28.dp)
        }

        // ── dictionary jump chips ──
        val names = result?.term?.glossaries?.map { it.dictName }?.distinct().orEmpty()
        val seriesDicts = remember(result) { chimahon.chardict.CharacterDictionary.seriesNames(context) }
        if (names.size > 1) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                names.forEachIndexed { i, name ->
                    GlassChip(
                        result?.term?.glossaries?.firstOrNull { it.dictName == name }?.let { chimahon.chardict.CharacterEntry.sourceLabel(name, it.glossary, seriesDicts) } ?: name, dictionary == i,
                        { dictionary = i; onJump(name) },
                        Modifier.widthIn(max = 200.dp),
                    )
                }
            }
        } else Box(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Glass.line))
        Box(Modifier.weight(1f)) { content() }

        // ── the bar at the thumb ──
        Box(Modifier.fillMaxWidth().height(1.dp).background(Glass.line))
        Column(Modifier.fillMaxWidth().background(Glass.panel).padding(horizontal = 14.dp, vertical = 12.dp)) {
            when {
                result == null || state == null -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { Arrows(arrowsEnabled, ::step) }
                bar == PopupLogic.Bar.MINE -> AddBar(word?.marked == true, mineStatus, WordMine.canUndo(mineKey), alts?.target, ::mark, ::add, ::unmine, ::add) { Arrows(arrowsEnabled, ::step) }
                else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassIcon("cards", size = 16.dp, tint = if (bar == PopupLogic.Bar.RATE_DUE) Glass.green else Glass.blue)
                        val done = answered
                        Text(if (done != null) "Answered: ${done.first}" else PopupLogic.barLine(bar), color = Glass.secondary, fontSize = Glass.caption, modifier = Modifier.weight(1f))
                        if (done != null) Pill("Undo", ::undo, small = true, icon = "undo", enabled = !undoing)
                        Arrows(arrowsEnabled, ::step, small = true)
                    }
                    if (answered == null) Row(Modifier.fillMaxWidth().height(60.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (i in 1..4) RateButton(PopupLogic.RATINGS[i - 1], (word?.preview?.labels ?: word?.newLabels)?.getOrNull(i - 1), i == 3, i == 1, Modifier.weight(1f)) { rate(i) }
                    }
                }
            }
        }
    }
    if (quick != null) QuickLookupCard(
        model = quick, media = quickMedia, onHeight = onQuickHeight, state = state, status = note ?: if (state == null) "" else word?.preview?.card.let { PopupLogic.statusLine(state, it?.created, it?.due, System.currentTimeMillis()) },
        bar = bar, marked = word?.marked == true, mine = mineStatus, undoable = WordMine.canUndo(mineKey), alts = alts, answered = answered?.first, undoing = undoing,
        labels = word?.preview?.labels ?: word?.newLabels, canOpenCard = ankiEnabled && added, hasCard = hasCard || makesCard, audioEnabled = audioEnabled, arrowsEnabled = arrowsEnabled,
        showPitchText = showPitchText,
        showPitchDiagram = showPitchDiagram,
        maxHeight = quickMaxHeight,
        actions = QuickActions(open = onOpenFull, audio = { press("audio") }, mark = ::mark, openCard = { press("open") }, mine = ::add, rate = ::rate, undo = ::undo, unmine = ::unmine),
        modifier = Modifier.matchParentSize(),
    )
    }
    }
}

@Composable
private fun Arrows(enabled: Boolean, step: (Int) -> Unit, small: Boolean = false) {
    if (!enabled) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val m = if (small) Modifier.size(36.dp) else Modifier
        GlassRoundButton("arrowUp", { step(-1) }, m, outlined = true, description = "Previous")
        GlassRoundButton("arrowDown", { step(1) }, m, outlined = true, description = "Next")
    }
}

/** One of Again / Hard / Good / Easy with its interval (when kumahon has the card's FSRS state); Good is the white one. */
@Composable
internal fun RateButton(label: String, interval: String?, good: Boolean, again: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RectangleShape
    Column(
        modifier.fillMaxWidth().height(60.dp).clip(shape)
            .background(if (good) Glass.ink else Glass.soft2)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        if (interval != null) Text(interval, color = if (good) Glass.onInk else Glass.ink, fontSize = Glass.heading, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(
            label, fontSize = if (interval != null) Glass.body else Glass.label, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Clip,
            color = if (good) Glass.onInk.copy(alpha = 0.6f) else if (again) Glass.red else Glass.secondary,
        )
    }
}

/** The reading with the line over its high morae and the drop of downstep [n] (the quick card and [PitchRows]); the plain reading when [diagram] is off. */
@Composable
internal fun PitchMorae(reading: String, n: Int, diagram: Boolean) {
    val pitch = kumahub.glossary.Reading.pitch(reading, n)
    if (pitch == null) {
        Text(reading, color = Glass.ink, fontSize = Glass.label, maxLines = 1)
        return
    }
    Row {
        pitch.morae.forEachIndexed { i, mora ->
            val high = diagram && pitch.high[i]
            val drop = diagram && pitch.drop == i
            Text(
                mora, color = Glass.ink, fontSize = Glass.label, maxLines = 1,
                modifier = Modifier
                    .drawBehind {
                        val w = 2.dp.toPx()
                        if (high) drawLine(Glass.ink.copy(alpha = 0.85f), Offset(0f, w / 2), Offset(size.width, w / 2), w)
                        if (drop) drawLine(Glass.ink.copy(alpha = 0.85f), Offset(size.width - w / 2, 0f), Offset(size.width - w / 2, size.height), w)
                    }
                    .padding(start = 1.dp, end = if (drop) 3.dp else 1.dp, top = 3.dp),
            )
        }
    }
}

/** The pitch under the headword: the reading with the line over its high morae and the drop, [n] and the pattern name, per distinct downstep number (the three settings decide what shows). */
@Composable
internal fun PitchRows(reading: String, result: LookupResult, diagram: Boolean, number: Boolean, text: Boolean) {
    if (reading.isEmpty() || !(diagram || number || text)) return
    val positions = kumahub.glossary.Reading.positions(result.term.pitches.map { it.pitchPositions.toList() }).take(3)
    if (positions.isEmpty()) return
    for (n in positions) {
        val pitch = kumahub.glossary.Reading.pitch(reading, n) ?: continue
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PitchMorae(reading, n, diagram)
            if (number) Text("[$n]", color = Glass.ink.copy(alpha = 0.85f), fontSize = Glass.caption, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RectangleShape).background(Glass.ink.copy(alpha = 0.12f)).padding(horizontal = 7.dp, vertical = 2.dp))
            if (text) Text(pitch.name, color = Glass.secondary, fontSize = Glass.caption)
        }
    }
}

/** wrapContentSize(TopStart) first: the host Box passes tight full-screen constraints, which size() obeys (the outline filled the screen); requiredSize alone would centre the box. */
/** The tapped word's ice outline and the short connector line to the card (all in px of the reader's window, as the card's offset). */
@Composable
internal fun GlassAnchorOutline(anchorX: Float, anchorY: Float, anchorW: Float, anchorH: Float, cardX: Float, cardY: Float, cardW: Float, cardH: Float) {
    val d = androidx.compose.ui.platform.LocalDensity.current
    with(d) {
        val pad = 3.dp.toPx()
        val left = anchorX - pad
        val top = anchorY - pad
        val right = anchorX + anchorW + pad
        val bottom = anchorY + anchorH + pad
        Box(
            Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).offset(left.toDp(), top.toDp()).size((right - left).toDp(), (bottom - top).toDp())
                .border(2.dp, Glass.ice, RectangleShape),
        )
        val t = 2.dp.toPx()
        val cx = (anchorX + anchorW / 2f)
        val cy = (anchorY + anchorH / 2f)
        val edge = 8.dp.toPx()
        val line: androidx.compose.ui.geometry.Rect? = when {
            cardX >= right -> { val y = cy.coerceIn(cardY + edge, cardY + cardH - edge); androidx.compose.ui.geometry.Rect(right, y - t / 2, cardX, y + t / 2) }
            cardX + cardW <= left -> { val y = cy.coerceIn(cardY + edge, cardY + cardH - edge); androidx.compose.ui.geometry.Rect(cardX + cardW, y - t / 2, left, y + t / 2) }
            cardY >= bottom -> { val x = cx.coerceIn(cardX + edge, cardX + cardW - edge); androidx.compose.ui.geometry.Rect(x - t / 2, bottom, x + t / 2, cardY) }
            cardY + cardH <= top -> { val x = cx.coerceIn(cardX + edge, cardX + cardW - edge); androidx.compose.ui.geometry.Rect(x - t / 2, cardY + cardH, x + t / 2, top) }
            else -> null
        }
        if (line != null && line.width > 0f && line.height > 0f) {
            Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).offset(line.left.toDp(), line.top.toDp()).size(line.width.toDp(), line.height.toDp()).background(Glass.ice))
        }
    }
}
