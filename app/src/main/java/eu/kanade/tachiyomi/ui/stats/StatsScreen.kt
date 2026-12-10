package eu.kanade.tachiyomi.ui.stats

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.toShareIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.feature.stats.retention.ImmersionRetentionJob
import tachiyomi.domain.immersion.model.RawTextRetention
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource
import java.io.File

/** The shared export handler of the Classic Stats screen and the Glass Stats page. */
@androidx.compose.runtime.Composable
internal fun StatsExportEffect(screenModel: StatsScreenModel) {
    val context = LocalContext.current
    LaunchedEffect(screenModel) {
            screenModel.exportDocuments.collect { document ->
                val file = withContext(Dispatchers.IO) {
                    File(context.cacheDir, "stats_exports").also(File::mkdirs)
                        .resolve(document.fileName)
                        .also { it.writeBytes(document.bytes) }
                }
                context.startActivity(file.getUriCompat(context).toShareIntent(context, document.mimeType))
            }
        }
}

/** The Stats screen's raw-text disclosure dialog (shared with the Glass Stats page). */
@androidx.compose.runtime.Composable
internal fun StatsRawTextDisclosure(screenModel: StatsScreenModel) {
    val context = LocalContext.current
    var showRawTextDisclosure by remember(screenModel) {
        mutableStateOf(screenModel.rawTextDisclosureRequired())
    }
        if (showRawTextDisclosure) {
            AlertDialog(
                onDismissRequest = {},
                title = {
                    Text(stringResource(KMR.strings.stats_raw_text_disclosure_title))
                },
                text = {
                    Text(stringResource(KMR.strings.stats_raw_text_disclosure_message))
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            screenModel.acknowledgeRawTextDisclosure(
                                RawTextRetention.UNTIL_DELETED,
                            )
                            showRawTextDisclosure = false
                        },
                    ) {
                        Text(stringResource(KMR.strings.stats_retention_until_deleted))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            screenModel.acknowledgeRawTextDisclosure(RawTextRetention.NEVER)
                            ImmersionRetentionJob.start(context)
                            showRawTextDisclosure = false
                        },
                    ) {
                        Text(stringResource(KMR.strings.stats_retention_never))
                    }
                },
            )
        }
}
