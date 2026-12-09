package eu.kanade.tachiyomi.ui.glass.settings

import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassToggle
import eu.kanade.tachiyomi.ui.glass.setup.SetupButton
import eu.kanade.tachiyomi.ui.reader.HachidoriMode
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

@Composable
internal fun HachidoriSettings(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(HachidoriMode.on(context)) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<HachidoriMode.Problem?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(MR.strings.hachidori_switch), fontSize = Glass.label)
                Text(
                    stringResource(
                        when {
                            busy -> MR.strings.hachidori_downloading
                            problem == HachidoriMode.Problem.NO_KUMAPIE -> MR.strings.hachidori_no_kumapie
                            problem == HachidoriMode.Problem.DOWNLOAD -> MR.strings.hachidori_download_failed
                            else -> MR.strings.hachidori_switch_sub
                        },
                    ),
                    color = Glass.secondary,
                    fontSize = Glass.body,
                )
            }
            GlassToggle(on, { want ->
                if (busy) return@GlassToggle
                problem = null
                if (!want) {
                    HachidoriMode.turnOff(context)
                    on = false
                    return@GlassToggle
                }
                busy = true
                scope.launch {
                    problem = HachidoriMode.turnOn(context)
                    on = problem == null
                    busy = false
                }
            })
        }
        if (on) {
            SetupButton(
                stringResource(MR.strings.hachidori_open),
                {
                    generateSequence(context) { (it as? ContextWrapper)?.baseContext }
                        .filterIsInstance<Activity>().firstOrNull()
                        ?.let { HachidoriMode.get(context).openSettings(it) }
                },
                primary = false,
                small = true,
            )
        }
    }
}
