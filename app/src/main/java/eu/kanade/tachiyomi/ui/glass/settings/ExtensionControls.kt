package eu.kanade.tachiyomi.ui.glass.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.Pill
import eu.kanade.tachiyomi.source.online.all.ChapterExtension
import eu.kanade.tachiyomi.source.online.all.ChapterExtensions
import eu.kanade.tachiyomi.source.online.all.PendingExtension
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

@Composable
internal fun ExtensionControls(extensions: List<ChapterExtension>) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val manager = remember { Injekt.get<SourceManager>() }
    val ready by manager.isInitialized.collectAsState()
    var pending by remember { mutableStateOf<PendingExtension?>(null) }
    var removing by remember { mutableStateOf<ChapterExtension?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val invalid = stringResource(MR.strings.chapter_extension_error)
    val duplicate = stringResource(MR.strings.chapter_extension_duplicate)
    val failed = stringResource(MR.strings.chapter_extension_failed)

    fun runChange(block: () -> PendingExtension?) {
        busy = true
        error = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { block() }
                if (result != null && extensions.any { it.file.nameWithoutExtension == result.packageName }) {
                    result.file.delete()
                    error = duplicate
                } else {
                    pending = result
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = invalid
                pending = null
            } catch (_: LinkageError) {
                error = failed
                pending = null
            } finally {
                busy = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runChange { ChapterExtensions.prepare(context, uri) }
    }
    Pill(
        stringResource(MR.strings.chapter_extension_add),
        { picker.launch(arrayOf("*/*")) },
        enabled = !busy && ready,
        small = true,
    )
    error?.let { Text(it, color = Glass.ink) }
    extensions.forEach { entry ->
        Column {
            Text(entry.file.nameWithoutExtension, color = Glass.secondary)
            if (entry.sources.isEmpty()) Text(failed, color = Glass.ink)
            Pill(stringResource(MR.strings.chapter_extension_remove), { removing = entry }, enabled = !busy, small = true)
        }
    }
    pending?.let { apk ->
        DisposableEffect(apk) { onDispose { apk.file.delete() } }
        AlertDialog(
            onDismissRequest = { if (!busy) pending = null },
            title = { Text(apk.packageName + " " + apk.version) },
            text = { Text(stringResource(MR.strings.chapter_extension_warning) + "\n\nSHA-256\n" + apk.signer) },
            confirmButton = {
                Pill(stringResource(MR.strings.chapter_extension_trust), {
                    runChange { ChapterExtensions.install(context, apk); null }
                }, enabled = !busy)
            },
            dismissButton = {
                Pill(stringResource(MR.strings.chapter_extension_cancel), { pending = null }, enabled = !busy)
            },
        )
    }
    removing?.let { entry ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(entry.file.nameWithoutExtension) },
            confirmButton = {
                Pill(stringResource(MR.strings.chapter_extension_remove), {
                    removing = null
                    runChange { ChapterExtensions.remove(entry); null }
                })
            },
            dismissButton = { Pill(stringResource(MR.strings.chapter_extension_cancel), { removing = null }) },
        )
    }
}
