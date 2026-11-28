package eu.kanade.tachiyomi.ui.glass.stats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.Pill
import eu.kanade.presentation.more.stats.StatsLoadable
import eu.kanade.presentation.more.stats.formatCount
import eu.kanade.tachiyomi.ui.stats.sessionRelinkTargets
import eu.kanade.tachiyomi.ui.stats.titleMutationBlockerLabel
import tachiyomi.domain.immersion.model.AnalyticsTitleRow
import tachiyomi.domain.immersion.model.ImmersionSession
import tachiyomi.domain.immersion.model.ImmersionTitleMutationPreview
import tachiyomi.domain.immersion.model.TitleId
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource

/**
 * "Move to another title" for a session, in Glass: search a title, pick it, see the exact preview, apply.
 * Same steps, data and callbacks as the Classic SessionTitleCorrectionDialog.
 */
@Composable
internal fun GlassSessionRelink(
    session: ImmersionSession,
    titleOptions: List<AnalyticsTitleRow>,
    preview: StatsLoadable<ImmersionTitleMutationPreview>,
    onDismiss: () -> Unit,
    onPreview: (TitleId) -> Unit,
    onApply: () -> Unit,
    onClearPreview: () -> Unit,
) {
    var query by remember(session.id) { mutableStateOf("") }
    var target by remember(session.id) { mutableStateOf<AnalyticsTitleRow?>(null) }
    val targets = remember(session, titleOptions, query) { sessionRelinkTargets(session, titleOptions, query) }
    val exact = preview.value
    GlassDialog(onDismiss) {
        Text(stringResource(KMR.strings.stats_session_correct_title), fontSize = Glass.heading, fontWeight = FontWeight.SemiBold)
        Note(stringResource(KMR.strings.stats_session_correct_title_summary))
        GlassSearchBox(
            query,
            {
                query = it
                target = null
                onClearPreview()
            },
            stringResource(KMR.strings.stats_title_choose_target),
        )
        if (target == null) {
            Column {
                targets.forEach { option ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Glass.r8))
                            .clickable {
                                target = option
                                query = option.displayTitle
                                onClearPreview()
                            }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                    ) {
                        Text(option.displayTitle, fontSize = Glass.body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(option.sourceKey, color = Glass.secondary, fontSize = Glass.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        when {
            exact != null -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(KMR.strings.stats_title_mutation_preview), fontSize = Glass.body, fontWeight = FontWeight.SemiBold)
                Line(stringResource(KMR.strings.stats_sessions), formatCount(exact.sessions))
                Line(stringResource(KMR.strings.stats_title_mutation_events), formatCount(exact.events))
                Line(stringResource(MR.strings.glass_stats_d_pages_seen), formatCount(exact.sourceUnits))
                Line(stringResource(KMR.strings.stats_title_mutation_anki_operations), formatCount(exact.ankiOperations))
                // no red in Glass: a blocked change is said in ice, a ready one quietly
                Text(
                    stringResource(if (exact.canApply) KMR.strings.stats_title_mutation_ready else KMR.strings.stats_title_mutation_blocked),
                    color = if (exact.canApply) Glass.secondary else Glass.ice,
                    fontSize = Glass.caption,
                )
                exact.blockers.forEach { Text(titleMutationBlockerLabel(it), color = Glass.ice, fontSize = Glass.caption) }
            }
            preview.error -> Text(stringResource(KMR.strings.stats_title_mutation_failed), color = Glass.ice, fontSize = Glass.caption)
            preview.refreshing -> Note(stringResource(KMR.strings.stats_loading_section))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
            Pill(stringResource(KMR.strings.stats_close), onDismiss, small = true)
            Pill(
                stringResource(if (exact == null) KMR.strings.stats_title_preview_change else KMR.strings.stats_title_apply_change),
                {
                    if (exact == null) target?.let { onPreview(it.titleId) } else onApply()
                },
                small = true,
                primary = true,
                enabled = !preview.refreshing && if (exact == null) target != null else exact.canApply,
            )
        }
    }
}
