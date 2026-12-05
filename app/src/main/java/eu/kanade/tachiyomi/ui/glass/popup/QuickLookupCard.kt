package eu.kanade.tachiyomi.ui.glass.popup

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chimahon.LookupResult
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassIcon
import eu.kanade.presentation.glass.GlassRoundButton
import eu.kanade.presentation.glass.Pill

/** What the quick card draws of a lookup result: headword, reading, first pitch number, frequencies and the meaning lines (kumapie's word-card logic). */
internal class QuickModel(
    val expression: String,
    val reading: String,
    val matched: String,
    val meaning: QuickMeaning.Card,
    val pitch: Int?,
    val moraCount: Int,
    val frequency: eu.kanade.tachiyomi.ui.dictionary.FreqBand.Band?,
    /** The first shown entry as a character card (null: an ordinary word), and the dictionary its face is read from. */
    val char: chimahon.chardict.CharacterEntry.Card? = null,
    val charDict: String = "",
    /** Not null = no entry to draw (word card A, E1 "No entry in your dictionaries" / E8 "Loading dictionaries…"): this dim line stands for the meanings, and + Add adds the bare word. */
    val note: String? = null,
    /** The lookup is still running: + Add is greyed until the real card replaces this one. */
    val loading: Boolean = false,
) {
    companion object {
        /** The tapped text as a card without an entry: the reading is the text itself when it is kana, else empty. */
        fun bare(text: String, note: String, loading: Boolean = false) = QuickModel(
            text, text.takeIf { t -> t.all { it in 'ぁ'..'ゖ' || it in 'ァ'..'ヺ' || it == 'ー' } }.orEmpty(), text,
            QuickMeaning.Card("", emptyList(), emptyList(), emptyList(), 0), null, 0, null, note = note, loading = loading,
        )
    }
}

/** Null = nothing to draw (no meaning text) or anything went wrong: the caller then shows today's popup. Never throws. */
internal fun quickModel(result: LookupResult?, context: android.content.Context): QuickModel? = runCatching {
    result ?: return@runCatching null
    val t = result.term
    // a per-series character dictionary is named by its work, never by its folder
    val series = chimahon.chardict.CharacterDictionary.seriesNames(context)
    fun label(g: chimahon.GlossaryEntry) = chimahon.chardict.CharacterEntry.sourceLabel(g.dictName, g.glossary, series)
    val meaning = QuickMeaning.of(t.glossaries.map { Triple(label(it), it.glossary, it.definitionTags) }) ?: return@runCatching null
    val shown = t.glossaries.getOrNull(meaning.index) // exactly the entry the meaning lines came from
    val char = shown?.let { chimahon.chardict.CharacterEntry.card(it.glossary) }
    val pitch = kumahub.glossary.Reading.positions(t.pitches.map { it.pitchPositions.toList() }).firstOrNull()
    val freqs = eu.kanade.tachiyomi.ui.dictionary.FreqBand.of(t.frequencies.toList())
    QuickModel(t.expression, t.reading, result.matched, meaning, pitch, kumahub.glossary.Reading.morae(t.reading).size, freqs, char, shown?.dictName.orEmpty())
}.onFailure { android.util.Log.w("QuickLookupCard", "no quick card: $it") }.getOrNull()

/** The handlers of GlassLookupCard (its own functions, not copies). */
internal class QuickActions(
    val open: () -> Unit,
    val audio: () -> Unit,
    val mark: () -> Unit,
    val openCard: () -> Unit,
    val mine: () -> Unit,
    val rate: (Int) -> Unit,
    val undo: () -> Unit,
    /** Undo of "Added" (the Add button's own). */
    val unmine: () -> Unit = {},
)

/** The other lookup results folded under the quick card (word card A, E2): one row = headword + first meaning; [index] is the result's place. */
internal class AltRow(val index: Int, val head: String, val gloss: String)
internal class AltGroup(val title: String, val rows: List<AltRow>)
internal class QuickAlts(val groups: List<AltGroup>, val more: Int, val target: String?, val onPick: (Int) -> Unit, val onMore: () -> Unit)

/**
 * Mockup A "Compact card": drawn natively over the (still rendering) dictionary page, so the first frame needs no WebView.
 * The card body, "N more - tap to open" and the arrows open today's full popup ([QuickActions.open]).
 */
@Composable
internal fun QuickLookupCard(
    model: QuickModel,
    media: Map<String, String>,
    onHeight: (Int) -> Unit,
    state: String?,
    status: String,
    bar: PopupLogic.Bar,
    marked: Boolean,
    mine: WordMine.S?,
    undoable: Boolean,
    alts: QuickAlts?,
    answered: String?,
    undoing: Boolean,
    labels: List<String>?,
    canOpenCard: Boolean,
    hasCard: Boolean, // the rating bar's Mark known only for a card stored here, as in the full card
    audioEnabled: Boolean,
    arrowsEnabled: Boolean,
    showPitchText: Boolean,
    actions: QuickActions,
    modifier: Modifier = Modifier,
    showPitchDiagram: Boolean = true,
    /** The popup's limit: a word card is as tall as its content up to this, then its meanings scroll. */
    maxHeight: androidx.compose.ui.unit.Dp = 480.dp,
) {
    LaunchedEffect(model.expression, model.reading) {
        withFrameNanos { }
        eu.kanade.tachiyomi.util.KumahonTiming.popupStep("quick card shown")
    }
    val colour = stateColour(state)
    val ch = model.char
    Column(
        // as tall as its content (a word up to the popup's limit, then its meanings scroll) and says so: the popup shrinks to it
        modifier.wrapContentHeight(Alignment.Top, unbounded = true).fillMaxWidth()
            .then(if (ch == null) Modifier.heightIn(max = maxHeight) else Modifier)
            .onSizeChanged { onHeight(it.height) }
            .background(Glass.panel).clickable(onClick = actions.open).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(if (ch == null) 6.dp else 10.dp),
    ) {
        if (ch != null) CharacterTop(model.expression, model.reading, model.matched, model.charDict, ch, media, colour, audioEnabled, actions.audio) else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
                for ((text, ruby) in kumahub.glossary.Reading.furigana(model.expression.ifEmpty { model.matched }, model.reading)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(ruby.ifEmpty { " " }, color = Glass.secondary, fontSize = Glass.caption, maxLines = 1)
                        Text(text, color = colour, fontSize = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1, lineHeight = 38.sp)
                    }
                }
            }
            if (audioEnabled && model.note == null) GlassRoundButton("speaker", actions.audio, Modifier.size(40.dp), description = "Play audio")
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val diagram = model.pitch != null && showPitchDiagram
            // with a pitch the reading carries its line (as in the full popup), also for a word written in kana only
            if (diagram) PitchMorae(model.reading.ifEmpty { model.expression }, model.pitch!!, true)
            else if (model.reading.isNotEmpty() && model.reading != model.expression) Text(model.reading, color = Glass.ink, fontSize = Glass.body, maxLines = 1)
            model.pitch?.let { n ->
                Text(
                    "$n", color = Glass.ink, fontSize = Glass.caption, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RectangleShape).background(Glass.soft2).padding(horizontal = 6.dp, vertical = 1.dp),
                )
                if (showPitchText) Text(QuickMeaning.patternKanji(n, model.moraCount), color = Glass.secondary, fontSize = Glass.caption, maxLines = 1)
            }
            if (model.frequency != null) {
                eu.kanade.tachiyomi.ui.dictionary.FreqBand.Pill(model.frequency)
            }
        }
        if (state != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(8.dp).clip(RectangleShape).background(colour))
            Text(status, color = Glass.secondary, fontSize = Glass.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val m = model.meaning
        if (model.note != null) Text(model.note, color = Glass.secondary, fontSize = Glass.body, modifier = Modifier.padding(top = 6.dp)) else Text(
            (listOf(m.dictionary) + m.tags).joinToString(" · ").uppercase(), color = Glass.secondary, fontSize = 11.sp,
            letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
        )
        // the meanings wrap (up to 4 lines each) and scroll in the space left, so the buttons stay at the bottom
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        m.lines.forEachIndexed { i, line ->
            Text("${i + 1}. $line", color = Glass.ink, fontSize = Glass.body, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        alts?.let { a ->
            for (g in a.groups) {
                Text(g.title, color = Glass.secondary, fontSize = 11.sp, letterSpacing = 1.sp, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
                for (r in g.rows) Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).clickable { a.onPick(r.index) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(r.head, color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(r.gloss, color = Glass.secondary, fontSize = Glass.body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
            }
            if (a.more > 0) Text("+${a.more} more", color = Glass.ice, fontSize = Glass.body, modifier = Modifier.clickable(onClick = a.onMore).padding(vertical = 8.dp))
        }
        if (m.others.isNotEmpty() || m.hidden > 0) {
            Text(
                buildAnnotatedString {
                    if (m.others.isNotEmpty()) append(m.others.take(3).joinToString(" · ") + " · ")
                    if (m.hidden > 0) {
                        withStyle(SpanStyle(color = Glass.ice)) { append("${m.hidden} more") }
                        append(" · ")
                    }
                    append("tap to open")
                },
                color = Glass.secondary, fontSize = Glass.caption, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        }
        }
        when {
            state == null -> Unit
            bar == PopupLogic.Bar.MINE -> AddBar(marked, mine, undoable, alts?.target, actions.mark, actions.mine, actions.unmine, actions.mine, enabled = !model.loading) { QuickArrows(arrowsEnabled, actions.open) }
            else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (hasCard) GlassRoundButton("check", actions.mark, Modifier.size(40.dp), description = "Marked known", tint = if (marked) Glass.green else null)
                    Box(
                        Modifier.size(40.dp).clip(RectangleShape).background(Glass.soft2).clickable(enabled = canOpenCard, onClick = actions.openCard),
                        contentAlignment = Alignment.Center,
                    ) { GlassIcon("cards", size = 22.dp, tint = Glass.blue, contentDescription = "Card") }
                    Box(Modifier.weight(1f))
                    if (answered != null) {
                        Text("Answered: $answered", color = Glass.secondary, fontSize = Glass.caption)
                        Pill("Undo", actions.undo, small = true, icon = "undo", enabled = !undoing)
                    }
                    QuickArrows(arrowsEnabled, actions.open)
                }
                if (answered == null) Row(Modifier.fillMaxWidth().height(60.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (i in 1..4) RateButton(PopupLogic.RATINGS[i - 1], labels?.getOrNull(i - 1), i == 3, i == 1, Modifier.weight(1f)) { actions.rate(i) }
                }
            }
        }
    }
}

/** The up / down of today's card step through the dictionary page, which is not visible here: they open it. */
@Composable
private fun QuickArrows(enabled: Boolean, open: () -> Unit) {
    if (!enabled) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassRoundButton("arrowUp", open, Modifier.size(40.dp), description = "Open")
        GlassRoundButton("arrowDown", open, Modifier.size(40.dp), description = "Open")
    }
}

/**
 * A character name (mockup A, "Face left"): the 3:4 face beside reading + headword, "native · romaji", the role and honorific chips and
 * the series; under both, up to two lines of the description and "More · tap to open". No face column when the entry has no portrait.
 */
@Composable
internal fun ColumnScope.CharacterTop(
    expression: String,
    reading: String,
    matched: String,
    charDict: String,
    ch: chimahon.chardict.CharacterEntry.Card,
    media: Map<String, String>,
    colour: androidx.compose.ui.graphics.Color,
    audioEnabled: Boolean,
    audio: () -> Unit,
    /** The full popup: the whole description, no "More" row, no headword when the Glass card above draws it. */
    full: Boolean = false,
    showHeadword: Boolean = true,
) {
    val key = ch.portrait?.let { "${charDict}\u0000$it" }
    // the page loads its media after the first frame: a plain block holds the face's place until then; no portrait or none came = no column
    val face by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, key, media) {
        value = withContext(Dispatchers.IO) {
            media[key]?.substringAfter("base64,", "")?.takeIf { it.isNotEmpty() }?.let {
                runCatching {
                    val b = android.util.Base64.decode(it, android.util.Base64.DEFAULT)
                    android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap()
                }.getOrNull()
            }
        }
    }
    // the grey block holds the face's place for a second at most; with no portrait by then there is no face column
    var waiting by remember(key) { mutableStateOf(true) }
    LaunchedEffect(key) { delay(1000); waiting = false }
    val phone = LocalConfiguration.current.screenWidthDp < 600
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (key != null && (face != null || waiting)) {
            val box = Modifier.size(if (phone) 84.dp else 120.dp, if (phone) 112.dp else 160.dp)
            face?.let { Image(it, null, box, contentScale = ContentScale.Crop, alignment = BiasAlignment(0f, -0.64f)) }
            ?: Box(box.background(Glass.soft2))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (showHeadword) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
                    for ((text, ruby) in kumahub.glossary.Reading.furigana(expression.ifEmpty { matched }, reading)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(ruby.ifEmpty { " " }, color = Glass.secondary, fontSize = Glass.caption, maxLines = 1)
                            Text(text, color = colour, fontSize = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1, lineHeight = 38.sp)
                        }
                    }
                }
                if (audioEnabled) GlassRoundButton("speaker", audio, Modifier.size(40.dp), description = "Play audio")
            }
            Text(
                buildAnnotatedString {
                    if (ch.native != null) { withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(ch.native) }; append(" · ") }
                    withStyle(SpanStyle(color = Glass.secondary)) { append(ch.romaji) }
                },
                color = Glass.ink, fontSize = Glass.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (ch.role != null || ch.honorific != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ch.role?.let { Chip(it, Glass.ice, Glass.panel) }
                ch.honorific?.let { Chip(it, Glass.soft2, Glass.ink) }
            }
            ch.series?.let { Text(it, color = Glass.secondary, fontSize = Glass.body, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
    ch.description?.let { Text(it, color = Glass.ink, fontSize = Glass.body, maxLines = if (full) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis) }
    if (!full) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        GlassIcon("chevDown", size = 16.dp, tint = Glass.ice)
        Text(buildAnnotatedString { withStyle(SpanStyle(color = Glass.ice)) { append("More") }; append(" · tap to open") }, color = Glass.secondary, fontSize = Glass.caption, maxLines = 1)
    }
}

@Composable
private fun Chip(text: String, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color) {
    Text(text, color = fg, fontSize = Glass.caption, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.background(bg).padding(horizontal = 9.dp, vertical = 3.dp))
}
