package eu.kanade.tachiyomi.ui.glass.popup

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassIcon
import eu.kanade.presentation.glass.GlassRoundButton
import eu.kanade.presentation.glass.Pill

/**
 * Word card A, the bottom of a word with no card here (quick card and full popup): Mark known (small, square) + a wide "+ Add";
 * Added · Undo / Not added · Retry once pressed; a known word only gets a small "Add anyway". [target] names the folded alternative picked.
 */
@Composable
internal fun AddBar(
    marked: Boolean,
    status: WordMine.S?,
    undoable: Boolean,
    target: String?,
    onMark: () -> Unit,
    onAdd: () -> Unit,
    onUndo: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    arrows: @Composable () -> Unit = {},
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (status == null) {
            GlassRoundButton("check", onMark, description = if (marked) "Marked known" else "Mark known", tint = if (marked) Glass.green else null)
            if (marked) { Pill("Add anyway", onAdd, small = true, enabled = enabled); Row(Modifier.weight(1f)) {} }
            else Pill(if (target != null) "Add · $target" else "Add", onAdd, Modifier.weight(1f), primary = true, icon = "plus", centered = true, enabled = enabled)
        } else {
            val failed = status == WordMine.S.FAILED
            Row(Modifier.weight(1f).height(Glass.button).background(Glass.soft2).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassIcon(if (failed) "alert" else "check", size = 18.dp, tint = if (failed) Glass.red else Glass.green)
                Text(if (failed) "Not added" else "Added", color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
                if (failed || undoable) Row(Modifier.fillMaxHeight().clickable(onClick = if (failed) onRetry else onUndo).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (failed) "Retry" else "Undo", color = Glass.ice, fontSize = Glass.label, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
        arrows()
    }
}
