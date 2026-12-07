package eu.kanade.tachiyomi.ui.dictionary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import chimahon.FrequencyEntry
import eu.kanade.presentation.glass.Glass

object FreqBand {
    data class Band(val label: String, val detail: String)

    fun of(entries: List<FrequencyEntry>): Band? {
        val best = entries.mapNotNull { e -> e.frequencies.firstOrNull()?.value?.takeIf { it > 0 } }.minOrNull() ?: return null
        return when {
            best <= 3_000 -> Band("Very common", "top 3 000")
            best <= 10_000 -> Band("Common", "top 10 000")
            best <= 30_000 -> Band("Uncommon", "top 30 000")
            else -> Band("Rare", "rank %,d".format(best).replace(',', ' '))
        }
    }

    @Composable
    fun Pill(band: Band, modifier: Modifier = Modifier) {
        Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(band.label, color = Glass.ice, fontSize = Glass.body, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(band.detail, color = Glass.secondary, fontSize = Glass.body, maxLines = 1)
        }
    }
}
