package eu.kanade.tachiyomi.ui.glass.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import eu.kanade.tachiyomi.source.online.all.ChapterExtensions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassRoundButton
import eu.kanade.presentation.glass.glassCard
import eu.kanade.tachiyomi.source.online.all.chapterName
import eu.kanade.tachiyomi.source.online.all.orderedChapterSources
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

internal fun movedName(names: List<String>, index: Int, delta: Int): String {
    val to = index + delta
    if (index !in names.indices || to !in names.indices) return names.joinToString("\n")
    return names.toMutableList().apply { add(to, removeAt(index)) }.joinToString("\n")
}

@Composable
internal fun ChapterSourceOrder() {
    val pref = remember { Injekt.get<UiPreferences>().chapterSourceOrder() }
    val order by pref.collectAsState()
    val extensions by ChapterExtensions.installed.collectAsState()
    val names = orderedChapterSources(order, extensions.flatMap { it.sources }).map { it.chapterName }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ExtensionControls(extensions) { pref.set("") }
        names.forEachIndexed { i, name ->
            Row(
                Modifier.fillMaxWidth().height(56.dp).glassCard().padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("${i + 1}", Modifier.width(20.dp), color = Glass.secondary, fontSize = Glass.body, fontWeight = FontWeight.Bold)
                Text(
                    name,
                    Modifier.weight(1f),
                    color = Glass.ink,
                    fontSize = Glass.label,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                GlassRoundButton(
                    "chevUp",
                    { pref.set(movedName(names, i, -1)) },
                    description = stringResource(MR.strings.glass_settings_move_up, name),
                    enabled = i > 0,
                    iconSize = 20.dp,
                )
                GlassRoundButton(
                    "chevDown",
                    { pref.set(movedName(names, i, 1)) },
                    description = stringResource(MR.strings.glass_settings_move_down, name),
                    enabled = i < names.lastIndex,
                    iconSize = 20.dp,
                )
            }
        }
    }
}
