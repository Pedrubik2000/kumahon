package kumahon.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val wordColours = mapOf("u" to K.red, "d" to K.green, "b" to K.blue)

fun bubbleText(text: String, rows: List<Triple<Int, Int, String>>): AnnotatedString = buildAnnotatedString {
    append(text)
    rows.forEach { (start, length, state) ->
        val c = wordColours[state] ?: return@forEach
        val from = start.coerceIn(0, text.length)
        val to = (start + length).coerceIn(from, text.length)
        if (to > from) addStyle(SpanStyle(color = c), from, to)
    }
}

@Composable
fun BubblePanel(text: String, cards: KumapieCards?, modifier: Modifier = Modifier) {
    var rows by remember(text) { mutableStateOf(emptyList<Triple<Int, Int, String>>()) }
    LaunchedEffect(text, cards) {
        rows = withContext(Dispatchers.IO) { runCatching { cards?.colourRows(text) }.getOrNull().orEmpty() }
    }
    val clipboard = LocalClipboardManager.current
    Column(modifier.widthIn(max = 560.dp).fillMaxWidth().background(Look.raised).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Bubble text", Modifier.weight(1f), color = Look.quiet, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            PillButton("Copy") { clipboard.setText(AnnotatedString(text)) }
        }
        Text(bubbleText(text, rows), Modifier.fillMaxWidth().heightIn(max = 160.dp).verticalScroll(rememberScrollState()), color = Look.text, fontSize = 22.sp, lineHeight = 32.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Legend(Look.text, "known")
            Legend(K.red, "new / learning")
            Legend(K.green, "due")
            Legend(K.blue, "mined")
        }
    }
}

@Composable
private fun Legend(colour: Color, label: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    Box(Modifier.size(8.dp).background(colour))
    Text(label, color = Look.quiet, fontSize = 13.sp)
}
