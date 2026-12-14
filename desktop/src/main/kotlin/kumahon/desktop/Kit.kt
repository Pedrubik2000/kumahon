package kumahon.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
fun Btn(label: String, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) =
    Box(
        modifier.height(48.dp).alpha(if (enabled) 1f else 0.4f).background(if (primary) Look.text else Look.soft).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (primary) Look.page else Look.text, fontWeight = FontWeight.Bold, maxLines = 1) }

@Composable
fun Opt(label: String, on: Boolean, onClick: () -> Unit) =
    Box(Modifier.heightIn(min = 40.dp).clickable(onClick = onClick).padding(end = 14.dp), contentAlignment = Alignment.CenterStart) {
        Text(label, color = if (on) Look.text else Look.quiet, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, fontSize = if (on) 16.sp else 14.sp, maxLines = 1)
    }

@Composable
fun Caps(text: String, modifier: Modifier = Modifier) =
    Text(text.uppercase(), modifier, color = Look.quiet, fontSize = 12.sp, letterSpacing = 0.12.em, maxLines = 1)

@Composable
fun Toggle(on: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) =
    Box(modifier.size(52.dp, 30.dp).background(if (on) Look.accent else Look.track).clickable { onChange(!on) }.padding(4.dp)) {
        Box(Modifier.size(22.dp).offset(x = if (on) 22.dp else 0.dp).background(if (on) Look.page else Look.text))
    }

@Composable
fun VolSlider(value: Int, max: Int, onValue: (Int) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    var w by remember { mutableStateOf(0) }
    val change by rememberUpdatedState(onValue)
    val done by rememberUpdatedState(onDone)
    val thumb = 16
    fun at(x: Float) = if (max <= 0 || w == 0) 0 else (x / w * max).roundToInt().coerceIn(0, max)
    val frac = if (max <= 0) 0f else (value.toFloat() / max).coerceIn(0f, 1f)
    Box(
        modifier.height(40.dp).onSizeChanged { w = it.width }
            .pointerInput(max) { detectTapGestures { change(at(it.x)); done() } }
            .pointerInput(max) { detectDragGestures(onDragStart = { change(at(it.x)) }, onDragEnd = { done() }, onDragCancel = { done() }) { c, _ -> c.consume(); change(at(c.position.x)) } },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(4.dp).background(Look.track))
        Box(Modifier.fillMaxWidth(frac).height(4.dp).background(Look.accent))
        Box(Modifier.offset { IntOffset(((w - thumb.dp.roundToPx()) * frac).roundToInt(), 0) }.size(thumb.dp).background(Look.text))
    }
}

@Composable
fun Overlay(close: () -> Unit, content: @Composable () -> Unit) =
    Box(
        Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.6f))
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = close),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {}) { content() }
    }
