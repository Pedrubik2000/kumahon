package eu.kanade.tachiyomi.ui.glass.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassPhoneBarRoom
import eu.kanade.presentation.glass.GlassRoundButton
import eu.kanade.presentation.glass.Meter
import eu.kanade.presentation.glass.Pill

@Composable
fun GlassPhoneReviewPage(model: GlassReviewModel) {
    ReviewPageVisible(model)
    DeleteCardConfirm(model)
    LaunchedEffect(Unit) { model.start() }
    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
        when {
            model.loading -> Unit
            model.card == null -> {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ReviewTitle(Modifier.weight(1f).padding(top = 12.dp))
                    if (model.canUndo) Pill("Undo", onClick = model::undo, icon = "undo", small = true)
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(bottom = GlassPhoneBarRoom), contentAlignment = Alignment.Center) {
                    ReviewEmpty(model, Modifier.fillMaxWidth().height(300.dp))
                }
            }
            else -> {
                val s = model.session
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("${s.done} of ${s.total}", fontSize = Glass.body, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Spacer(Modifier.weight(1f))
                            ReviewCounts(s, Glass.caption)
                        }
                        Meter(fraction = if (s.total == 0) 0f else s.done.toFloat() / s.total)
                    }
                    ReviewSoundIcon(model)
                    if (model.canUndo) Pill("Undo", onClick = model::undo, icon = "undo", small = true)
                    GlassRoundButton("trash", onClick = { model.confirmDelete = true }, description = "Delete card")
                }
                ReviewCard(model, Modifier.weight(1f).fillMaxWidth().padding(top = 12.dp))
                Spacer(Modifier.height(GlassPhoneBarRoom))
            }
        }
    }
}
