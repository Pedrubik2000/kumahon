package eu.kanade.presentation.reader.glass

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassChip
import eu.kanade.presentation.glass.GlassIcon
import eu.kanade.presentation.glass.GlassToggle
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import tachiyomi.core.common.preference.Preference
import tachiyomi.presentation.core.util.collectAsState

// The Glass rows of the settings panel (mockup A): captions, pills, a segmented pill, toggles, sliders, mode tiles.

/** 12sp uppercase caption above a group. */
@Composable
internal fun GlassCap(text: String, modifier: Modifier = Modifier, first: Boolean = false) {
    Text(
        text.uppercase(),
        modifier.padding(top = if (first) 4.dp else 12.dp, bottom = 4.dp),
        color = Glass.secondary,
        fontSize = Glass.caption,
        letterSpacing = 1.2.sp,
    )
}

/** Wrapping pills (selected = white); [options] are (label, value) pairs. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> GlassPills(options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (label, value) -> GlassChip(label, selected = value == selected, onClick = { onSelect(value) }) }
    }
}

/** [GlassPills] bound to a preference. */
@Composable
internal fun <T> GlassPrefPills(pref: Preference<T>, options: List<Pair<String, T>>) {
    val value by pref.collectAsState()
    GlassPills(options, value) { pref.set(it) }
}

/** The segmented pill (Single / Double / Auto). */
@Composable
internal fun <T> GlassSegmented(options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RectangleShape).padding(3.dp),
    ) {
        options.forEach { (label, value) ->
            val on = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(36.dp)
                    .clip(RectangleShape)
                    .clickable { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (on) Glass.ink else Glass.secondary,
                    fontSize = if (on) Glass.label else Glass.body,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
internal fun <T> GlassPrefSegmented(pref: Preference<T>, options: List<Pair<String, T>>) {
    val value by pref.collectAsState()
    GlassSegmented(options, value) { pref.set(it) }
}

/** Label (+ optional 12sp hint) and a Glass toggle on the right. */
@Composable
internal fun GlassToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, hint: String? = null) {
    Row(Modifier.fillMaxWidth().height(if (hint == null) 40.dp else 52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp)
            hint?.let { Text(it, color = Glass.secondary, fontSize = Glass.caption) }
        }
        GlassToggle(checked, onChange)
    }
}

@Composable
internal fun GlassPrefToggle(label: String, pref: Preference<Boolean>, hint: String? = null) {
    val checked by pref.collectAsState()
    GlassToggleRow(label, checked, { pref.set(it) }, hint)
}

/** A short setting with its options inline (label left, options right; the selected one white and bold): Page layout, Page turn. */
@Composable
internal fun <T> GlassInlineOptions(label: String, options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 15.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { (text, value) -> GlassChip(text, selected = value == selected, onClick = { onSelect(value) }) }
        }
    }
}

@Composable
internal fun <T> GlassPrefInlineOptions(label: String, pref: Preference<T>, options: List<Pair<String, T>>) {
    val value by pref.collectAsState()
    GlassInlineOptions(label, options, value) { pref.set(it) }
}

/** A setting with many values: shows the current value and opens a short list (square, no outline) when tapped. */
@Composable
internal fun <T> GlassValueRow(label: String, options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.second == selected }?.first ?: ""
    Box {
        Row(
            Modifier.fillMaxWidth().height(40.dp).clickable { open = true },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(label, Modifier.weight(1f), fontSize = 15.sp)
            Text(current, color = Glass.secondary, fontSize = Glass.body, maxLines = 1)
            GlassIcon("chevRight", size = 16.dp, tint = Glass.secondary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Glass.raised, shape = RectangleShape, tonalElevation = 0.dp, shadowElevation = 0.dp) {
            options.forEach { (text, value) ->
                val on = value == selected
                DropdownMenuItem(
                    text = { Text(text, color = if (on) Glass.ink else Glass.secondary, fontSize = Glass.body, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal) },
                    onClick = { open = false; onSelect(value) },
                )
            }
        }
    }
}

@Composable
internal fun <T> GlassPrefValueRow(label: String, pref: Preference<T>, options: List<Pair<String, T>>) {
    val value by pref.collectAsState()
    GlassValueRow(label, options, value) { pref.set(it) }
}

/** label | slider | value, as in the mockup's filter rows. */
@Composable
internal fun GlassSliderRow(label: String, value: Int, range: IntRange, valueText: String, onChange: (Int) -> Unit) {
    // a two-line label ("Tapped text size") was cut at a fixed 40 dp
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.width(92.dp), fontSize = Glass.body, maxLines = 2)
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.toInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = Glass.ink,
                activeTrackColor = Glass.ink,
                inactiveTrackColor = Glass.track,
            ),
        )
        Text(valueText, Modifier.width(44.dp), fontSize = Glass.caption, color = Glass.secondary, textAlign = TextAlign.End, maxLines = 1)
    }
}

@Composable
internal fun GlassDivider() {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(1.dp).background(Glass.line))
}

/** The 3x2 grid of reading-mode tiles (selected = white). */
@Composable
internal fun GlassModeTiles(selected: ReadingMode, onSelect: (ReadingMode) -> Unit, label: @Composable (ReadingMode) -> String) {
    val order = listOf(
        ReadingMode.DEFAULT, ReadingMode.RIGHT_TO_LEFT, ReadingMode.LEFT_TO_RIGHT,
        ReadingMode.VERTICAL, ReadingMode.WEBTOON, ReadingMode.CONTINUOUS_VERTICAL,
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        order.chunked(3).forEach { rowModes ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowModes.forEach { mode ->
                    val on = mode == selected
                    val ink = if (on) Glass.ink else Glass.secondary
                    Column(
                        Modifier
                            .weight(1f)
                            .height(78.dp)
                            .clip(RectangleShape)
                            .then(if (on) Modifier else Modifier.background(Glass.soft2))
                            .clickable { onSelect(mode) }
                            .padding(horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        ModeGlyph(mode, ink)
                        Text(label(mode), color = ink, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 2, textAlign = TextAlign.Center, lineHeight = 14.sp)
                    }
                }
            }
        }
    }
}

/** A tiny line drawing of the mode: pages (one, two, a strip) and the reading direction arrow. */
@Composable
private fun ModeGlyph(mode: ReadingMode, ink: Color) {
    Canvas(Modifier.size(56.dp, 34.dp)) {
        val stroke = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round)
        fun page(x: Float, y: Float, w: Float, h: Float) = drawRoundRect(ink, Offset(x.dp.toPx(), y.dp.toPx()), Size(w.dp.toPx(), h.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()), stroke)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(ink, Offset(x1.dp.toPx(), y1.dp.toPx()), Offset(x2.dp.toPx(), y2.dp.toPx()), 1.6.dp.toPx(), StrokeCap.Round)
        when (mode) {
            ReadingMode.RIGHT_TO_LEFT, ReadingMode.LEFT_TO_RIGHT -> {
                page(10f, 2f, 17f, 24f); page(30f, 2f, 17f, 24f)
                val rtl = mode == ReadingMode.RIGHT_TO_LEFT
                val (a, b) = if (rtl) 46f to 12f else 12f to 46f
                line(a, 31f, b, 31f)
                val d = if (rtl) 3f else -3f
                line(b, 31f, b + d, 28.5f); line(b, 31f, b + d, 33.5f)
            }
            ReadingMode.VERTICAL -> {
                page(18f, 1f, 20f, 30f)
                line(46f, 6f, 46f, 28f); line(46f, 28f, 43.5f, 25f); line(46f, 28f, 48.5f, 25f)
            }
            ReadingMode.WEBTOON -> {
                page(18f, 0f, 20f, 34f)
                line(23f, 9f, 33f, 9f); line(23f, 17f, 33f, 17f); line(23f, 25f, 33f, 25f)
            }
            ReadingMode.CONTINUOUS_VERTICAL -> {
                page(18f, 0f, 20f, 15f); page(18f, 19f, 20f, 15f)
            }
            else -> page(18f, 2f, 20f, 30f)
        }
    }
}
