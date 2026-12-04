package eu.kanade.tachiyomi.ui.dictionary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chimahon.FrequencyEntry
import eu.kanade.presentation.glass.Glass

/**
 * How common a word is, as one coloured pill (mockup C "Band pill", jefe 2026-12-03): the best (lowest) rank of all
 * frequency dictionaries, cut into four bands.
 * ponytail: fixed cut-offs for rank lists (JPDB, Jiten); occurrence-count lists would read wrong, add per-dict kinds if one is installed.
 */
object FreqBand {
    data class Band(val label: String, val detail: String, val colour: Color)

    private val GREEN = Color(0xFF2F9E5B)
    private val BLUE = Color(0xFF3B6FD8)
    private val AMBER = Color(0xFFC98A1B)
    private val GREY = Color(0xFF6B6B6B)

    fun of(entries: List<FrequencyEntry>): Band? {
        val best = entries.mapNotNull { e -> e.frequencies.firstOrNull()?.value?.takeIf { it > 0 } }.minOrNull() ?: return null
        return when {
            best <= 3_000 -> Band("Very common", "top 3 000", GREEN)
            best <= 10_000 -> Band("Common", "top 10 000", BLUE)
            best <= 30_000 -> Band("Uncommon", "top 30 000", AMBER)
            else -> Band("Rare", "rank %,d".format(best).replace(',', ' '), GREY)
        }
    }

    /** A term tag's colour: blue = part of speech, green = common / priority, grey = the rest (uk, abbr, usage notes). */
    fun tagColour(text: String, code: String?): Color {
        val k = (code ?: text).trim().lowercase()
        return when {
            k == "★" || "common" in k || "priority" in k || k.matches(Regex("(news|ichi|spec|gai)\\d|nf\\d+")) -> GREEN
            k.matches(Regex("(n|v|adj|adv|aux|conj|cop|ctr|exp|int|num|pn|pref|prt|suf|unc|vs|vk|vz)([-\\w]*)?")) ||
                k in setOf("noun", "verb", "adjective", "adverb", "particle", "expression", "suffix", "prefix", "counter", "pronoun", "interjection", "conjunction") -> BLUE
            else -> GREY
        }
    }

    @Composable
    fun Pill(band: Band, modifier: Modifier = Modifier) {
        Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(band.label, Modifier.background(band.colour).padding(horizontal = 8.dp, vertical = 2.dp), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(band.detail, color = Glass.secondary, fontSize = Glass.caption, maxLines = 1)
        }
    }
}
