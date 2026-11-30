package eu.kanade.tachiyomi.ui.glass.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassAccent
import eu.kanade.presentation.glass.GlassChip
import eu.kanade.presentation.glass.GlassIcon
import eu.kanade.presentation.glass.GlassToggle
import eu.kanade.presentation.glass.Meter
import eu.kanade.presentation.glass.glassAccent
import eu.kanade.presentation.glass.setGlassAccent
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

/** Settings › Look (phone page and tablet pane): the explanation and the picker. */
@Composable
internal fun GlassLookSettings() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(MR.strings.glass_look_why_settings), color = Glass.secondary, fontSize = Glass.label)
        GlassLookPicker()
    }
}

/**
 * "Live screen": a preview made of the app's own components (so it recolours by itself) and a strip of five swatches;
 * a tap applies the colour at once. One column, at most 520dp wide, on a phone and on the tablet's pane alike.
 */
@Composable
internal fun GlassLookPicker(modifier: Modifier = Modifier) {
    Column(modifier.widthIn(max = 520.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Preview()
        Strip()
    }
}

@Composable
private fun Preview() {
    // a picture of what the colour changes: it takes no taps and reads as one thing
    Box {
        Column(Modifier.clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(MR.strings.glass_look_prev_volume), fontSize = Glass.body)
                Meter(0.7f, Modifier.fillMaxWidth(), color = Glass.ice)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(MR.strings.glass_look_prev_toggle), Modifier.weight(1f), fontSize = Glass.label)
                GlassToggle(checked = true, onCheckedChange = {})
            }
            Row {
                GlassChip(stringResource(MR.strings.glass_look_prev_reading), selected = true, onClick = {}, count = "54")
                GlassChip(stringResource(MR.strings.glass_look_prev_plan), selected = false, onClick = {}, count = "193")
            }
            Text(stringResource(MR.strings.glass_look_prev_fetch), color = Glass.ice, fontSize = Glass.body)
            Text(
                buildAnnotatedString {
                    append("すみません、")
                    withStyle(SpanStyle(background = Glass.ice.copy(alpha = 0.3f))) { append("出勤") }
                    append("前に送ってもらっちゃって")
                },
                fontSize = 22.sp,
            )
        }
        Box(Modifier.matchParentSize().pointerInput(Unit) { })
    }
}

private val SWATCH = 48.dp
private val GAP = 8.dp

@Composable
private fun Strip() {
    val chosen = glassAccent.value
    BoxWithConstraints(Modifier.fillMaxWidth().background(Glass.soft).padding(8.dp)) {
        val swatches = SWATCH * 5 + GAP * 4
        // the name goes after the squares when it fits, else under them (a 360dp phone and "No colour")
        val inline = maxWidth >= swatches + GAP * 2 + 96.dp
        val squares: @Composable () -> Unit = {
            Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                GlassAccent.entries.forEach { a ->
                    val on = a == chosen
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            Modifier
                                .size(SWATCH)
                                .background(a.dark)
                                .semantics {
                                    contentDescription = a.label
                                    selected = on
                                    role = Role.RadioButton
                                }
                                .clickable { setGlassAccent(a) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (on) GlassIcon("check", size = 24.dp, tint = Color.Black)
                        }
                        Box(Modifier.size(SWATCH, 4.dp).background(if (on) Color.White else Color.Transparent))
                    }
                }
            }
        }
        val name: @Composable () -> Unit = {
            Text(chosen.label, fontSize = Glass.label, fontWeight = FontWeight.Bold)
        }
        if (inline) {
            Row(horizontalArrangement = Arrangement.spacedBy(GAP * 2), verticalAlignment = Alignment.Top) {
                squares()
                Box(Modifier.height(SWATCH), contentAlignment = Alignment.CenterStart) { name() }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                squares()
                name()
            }
        }
    }
}
