package kumahon.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ReaderPanel(prefs: ReaderPrefs, modifier: Modifier = Modifier, sharpenFailing: Boolean = false, hayaiFailing: Boolean = false, readingAgain: Boolean = false, onReadAgain: (() -> Unit)? = null) =
    Column(
        modifier.padding(12.dp).width(320.dp).background(Look.panel)
            .clickable(remember { MutableInteractionSource() }, indication = null) {}.padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Reader", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Caps("Light", Modifier.padding(top = 4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Brightness", Modifier.weight(1f))
            Text("${prefs.brightness}%", color = Look.quiet)
        }
        VolSlider(prefs.brightness - DIM_MIN, 100 - DIM_MIN, { prefs.light(brightness = it + DIM_MIN) }, {}, Modifier.fillMaxWidth())
        SwitchRow("Grey pages", prefs.grey) { prefs.light(grey = it) }
        SwitchRow("Invert colours", prefs.invert) { prefs.light(invert = it) }
        Btn("Reset light", enabled = prefs.brightness < 100 || prefs.grey || prefs.invert) { prefs.light(100, grey = false, invert = false) }
        Caps("Page", Modifier.padding(top = 8.dp))
        SwitchRow("Sharper pages", prefs.sharper) { prefs.sharper(it) }
        if (prefs.sharper) {
            SHARPER_MODELS.forEach { (m, label) -> Opt(label, prefs.sharperModel == m) { prefs.useModel(m) } }
            Text(if (sharpenFailing) "The sharpen server on this PC does not answer (port 8805), or does not have this model." else "Small pages are redrawn at twice their size by kumahon-sharpen on this PC.", color = Look.quiet, fontSize = 13.sp)
        }
        SwitchRow("Better text (Hayai)", prefs.hayai) { prefs.hayai(it) }
        if (prefs.hayai) {
            Text(if (hayaiFailing) "Needs the Sharper pages server (kumahon-sharpen) on this PC. It does not answer, so pages keep the Google Lens text." else "After Google Lens finds the text, Hayai OCR in kumahon-sharpen on this PC reads each box again, a few pages ahead.", color = Look.quiet, fontSize = 13.sp)
        }
        if (onReadAgain != null) Btn(if (readingAgain) "Reading this page's text…" else "Read this page's text again", enabled = !readingAgain, onClick = onReadAgain)
        Caps("Scroll view", Modifier.padding(top = 8.dp))
        SwitchRow("Fit width", prefs.fitWidth) { prefs.fitWidth(it) }
    }

@Composable
private fun SwitchRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Toggle(on, onChange = onChange)
    }

@Composable
fun BookmarkMarks(marks: Set<Int>, count: Int, onMark: (Int) -> Unit, modifier: Modifier = Modifier) =
    BoxWithConstraints(modifier.fillMaxWidth().height(16.dp)) {
        for (m in marks) {
            val x = maxWidth * ((m - 0.5f) / count).coerceIn(0f, 1f) - 8.dp
            Box(Modifier.offset(x = x).size(16.dp).clickable { onMark(m) }, contentAlignment = Alignment.Center) { Ic("bookmarkFill", Look.accent, 12) }
        }
    }
