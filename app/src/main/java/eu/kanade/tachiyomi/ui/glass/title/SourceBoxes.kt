package eu.kanade.tachiyomi.ui.glass.title

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.StatusColours
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

/**
 * One box: [number] inside (null on a volume box = too narrow for it), or for a merged run its [gapRange]
 * ("20–24 missing" when it fits, else just the range when that fits, else nothing). A missing box is dashed (or solid)
 * per the colour set; the on-device box is dim, the queued one takes the palette's queued colour.
 */
@Composable
internal fun SourceBoxCell(number: Int?, state: BoxState, colours: StatusColours, modifier: Modifier, gapRange: String? = null) {
    val shape = RectangleShape
    val queued = colours.of(VolState.QUEUED).border ?: Glass.queued
    val (fill, ink) = when (state) {
        BoxState.HAVE -> colours.have to colours.haveInk
        BoxState.HERE -> colours.have.copy(alpha = 0.35f) to Glass.ink
        BoxState.QUEUED -> queued to colours.haveInk
        BoxState.NONE -> colours.missingFill to colours.missing.copy(alpha = 1f)
    }
    BoxWithConstraints(
        modifier
            .height(22.dp)
            .clip(shape)
            .background(fill)
            .dashedBorder(if (state == BoxState.NONE) colours.missing else null, 1.5.dp, colours.missingDashed, shape),
        contentAlignment = Alignment.Center,
    ) {
        // ~6 dp a character at 10 sp bold, plus the padding
        fun fits(s: String) = maxWidth >= (6 * s.length + 6).dp
        val label = if (gapRange == null) {
            number?.toString().orEmpty()
        } else {
            stringResource(MR.strings.glass_title_gap, gapRange).takeIf { fits(it) } ?: gapRange.takeIf { fits(it) }.orEmpty()
        }
        Text(
            label,
            color = ink,
            fontSize = if (gapRange != null) 10.sp else 9.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            modifier = Modifier.padding(horizontal = 1.dp),
        )
    }
}
