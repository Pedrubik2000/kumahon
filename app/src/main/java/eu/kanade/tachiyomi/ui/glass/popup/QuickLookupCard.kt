package eu.kanade.tachiyomi.ui.glass.popup

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
    val frequencies: List<String>,
)

/** Null = nothing to draw (no meaning text) or anything went wrong: the caller then shows today's popup. Never throws. */
internal fun quickModel(result: LookupResult?): QuickModel? = runCatching {
    result ?: return@runCatching null
    val t = result.term
    val meaning = QuickMeaning.of(t.glossaries.map { Triple(it.dictName, it.glossary, it.definitionTags) }) ?: return@runCatching null
    val pitch = PopupLogic.positions(t.pitches.map { it.pitchPositions.toList() }).firstOrNull()
    val freqs = t.frequencies.mapNotNull { e -> e.frequencies.firstOrNull()?.let { "${e.dictName} ${it.displayValue}" } }.take(2)
    QuickModel(t.expression, t.reading, result.matched, meaning, pitch, PopupLogic.morae(t.reading).size, freqs)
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
)

/**
 * Mockup A "Compact card": drawn natively over the (still rendering) dictionary page, so the first frame needs no WebView.
 * The card body, "N more - tap to open" and the arrows open today's full popup ([QuickActions.open]).
 */
@Composable
internal fun QuickLookupCard(
    model: QuickModel,
    state: String?,
    status: String,
    bar: PopupLogic.Bar,
    marked: Boolean,
    added: Boolean,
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
) {
    LaunchedEffect(model.expression, model.reading) {
        withFrameNanos { }
        eu.kanade.tachiyomi.util.KumahonTiming.popupStep("quick card shown")
    }
    val colour = stateColour(state)
    Column(
        modifier.fillMaxSize().background(Glass.panel).clickable(onClick = actions.open).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
                for ((text, ruby) in PopupLogic.furigana(model.expression.ifEmpty { model.matched }, model.reading)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(ruby.ifEmpty { " " }, color = Glass.secondary, fontSize = Glass.caption, maxLines = 1)
                        Text(text, color = colour, fontSize = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1, lineHeight = 38.sp)
                    }
                }
            }
            if (audioEnabled) GlassRoundButton("speaker", actions.audio, Modifier.size(40.dp), description = "Play audio")
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (model.reading.isNotEmpty() && model.reading != model.expression) Text(model.reading, color = Glass.ink, fontSize = Glass.body, maxLines = 1)
            model.pitch?.let { n ->
                Text(
                    "$n", color = Glass.ink, fontSize = Glass.caption, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RectangleShape).background(Glass.soft2).padding(horizontal = 6.dp, vertical = 1.dp),
                )
                if (showPitchText) Text(QuickMeaning.patternKanji(n, model.moraCount), color = Glass.secondary, fontSize = Glass.caption, maxLines = 1)
            }
            if (model.frequencies.isNotEmpty()) {
                Text(model.frequencies.joinToString(" · "), color = Glass.secondary, fontSize = Glass.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (state != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(8.dp).clip(RectangleShape).background(colour))
            Text(status, color = Glass.secondary, fontSize = Glass.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val m = model.meaning
        Text(
            (listOf(m.dictionary) + m.tags).joinToString(" · ").uppercase(), color = Glass.secondary, fontSize = 11.sp,
            letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
        )
        // the meanings wrap (up to 4 lines each) and scroll in the space left, so the buttons stay at the bottom
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        m.lines.forEachIndexed { i, line ->
            Text("${i + 1}. $line", color = Glass.ink, fontSize = Glass.body, maxLines = 4, overflow = TextOverflow.Ellipsis)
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
        when {
            state == null -> Unit
            bar == PopupLogic.Bar.MINE -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(if (marked) "Known" else "Mark known", actions.mark, Modifier.weight(1f), primary = !marked, icon = "check", centered = true)
                Pill(if (added) "Mined" else "Mine", actions.mine, icon = if (added) "check" else "plus")
                QuickArrows(arrowsEnabled, actions.open)
            }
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
