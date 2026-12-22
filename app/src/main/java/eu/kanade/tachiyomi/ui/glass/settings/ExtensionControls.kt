package eu.kanade.tachiyomi.ui.glass.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import eu.kanade.tachiyomi.source.online.all.ChapterCatalog
import eu.kanade.tachiyomi.source.online.all.CatalogItem
import kotlinx.coroutines.ensureActive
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
internal fun ExtensionControls(extensions: List<ChapterExtension>, reset: () -> Unit) {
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
    val allowed = remember { ChapterCatalog.bundled(context) }
    var catalog by remember { mutableStateOf(ChapterCatalog.cached(context, allowed)) }
    var offline by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(true) }
    var selection by remember { mutableStateOf(emptyList<CatalogItem>()) }
    var progress by remember { mutableStateOf<String?>(null) }
    val installed = extensions.associateBy { it.pkg }
    val missing = catalog.filter { it.pkg !in installed }
    val updates = catalog.filter { item ->
        installed[item.pkg]?.let { it.signer == ChapterCatalog.key && it.code < item.code } == true
    }
    val enabled = ready && !busy && !checking

    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        try {
            catalog = withContext(Dispatchers.IO) { ChapterCatalog.refresh(context, allowed) }
            ChapterExtensions.rank(catalog)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            offline = true
        } finally {
            checking = false
        }
    }

    fun install(items: List<CatalogItem>) {
        selection = emptyList()
        busy = true
        error = null
        scope.launch {
            try {
                val failures = mutableListOf<String>()
                for (item in items) {
                    ensureActive()
                    progress = item.name
                    try {
                        withContext(Dispatchers.IO) { ChapterCatalog.install(context, item, installed[item.pkg]) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        android.util.Log.w("ChapterCatalog", item.pkg, e)
                        failures.add(item.name)
                    } catch (e: LinkageError) {
                        android.util.Log.w("ChapterCatalog", item.pkg, e)
                        failures.add(item.name)
                    }
                }
                if (failures.isNotEmpty()) error = failed + " " + failures.joinToString()
            } finally {
                busy = false
                progress = null
            }
        }
    }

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
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(stringResource(MR.strings.catalog_all), { selection = missing }, enabled = enabled && missing.isNotEmpty(), small = true)
        Pill(stringResource(MR.strings.catalog_update), { install(updates) }, enabled = enabled && updates.isNotEmpty(), small = true)
    }
    if (checking) Text(stringResource(MR.strings.catalog_checking), color = Glass.secondary)
    if (offline) Text(stringResource(MR.strings.catalog_cached), color = Glass.secondary)
    progress?.let { Text("$it…", color = Glass.ink) }
    error?.let { Text(it, color = Glass.ink) }
    catalog.forEachIndexed { index, item ->
        val entry = installed[item.pkg]
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${index + 1}. ${item.name}", color = Glass.ink)
                val version = entry?.version ?: item.version
                Text(if (item in updates) "$version → ${item.version}" else version, color = Glass.secondary)
                if (entry != null && entry.signer != ChapterCatalog.key) {
                    Text(stringResource(MR.strings.catalog_other_signer), color = Glass.ink)
                }
                if (entry != null && entry.sources.isEmpty()) Text(failed, color = Glass.ink)
            }
            if (entry == null) {
                Pill(stringResource(MR.strings.catalog_add), { selection = listOf(item) }, enabled = enabled, small = true)
            } else {
                Pill(stringResource(MR.strings.chapter_extension_remove), { removing = entry }, enabled = !busy, small = true)
            }
        }
    }
    if (selection.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { selection = emptyList() },
            title = { Text("Keiyoushi") },
            text = {
                Text(selection.joinToString { it.name } + "\n\n" + stringResource(MR.strings.catalog_trust) +
                    "\n\nSHA-256\n" + ChapterCatalog.key)
            },
            confirmButton = { Pill(stringResource(MR.strings.chapter_extension_trust), { install(selection) }) },
            dismissButton = { Pill(stringResource(MR.strings.chapter_extension_cancel), { selection = emptyList() }) },
        )
    }
    Pill(
        stringResource(MR.strings.chapter_extension_add),
        { picker.launch(arrayOf("*/*")) },
        enabled = !busy && ready,
        small = true,
    )
    extensions.filter { entry -> catalog.none { it.pkg == entry.pkg } }.forEach { entry ->
        Column {
            Text(entry.file.nameWithoutExtension, color = Glass.secondary)
            if (allowed.any { it.pkg == entry.pkg }) Text(stringResource(MR.strings.catalog_dropped), color = Glass.ink)
            if (entry.sources.isEmpty()) Text(failed, color = Glass.ink)
            Pill(stringResource(MR.strings.chapter_extension_remove), { removing = entry }, enabled = !busy, small = true)
        }
    }
    if (extensions.size > 1) Pill(stringResource(MR.strings.catalog_reset), reset, enabled = !busy, small = true)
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
