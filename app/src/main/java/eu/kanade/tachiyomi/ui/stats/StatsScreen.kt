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
import eu.kanade.presentation.more.stats.StatsScreenContent
import eu.kanade.presentation.more.stats.StatsScreenState
import eu.kanade.tachiyomi.ui.glass.openMangaTitleAsync
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.toShareIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.feature.stats.anki.AnkiInventorySyncJob
import mihon.feature.stats.retention.ImmersionRetentionJob
import tachiyomi.domain.immersion.model.RawTextRetention
import tachiyomi.domain.immersion.model.TitleId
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

/** The Stats tab bodies wired to [screenModel] (shared with the Glass Stats page, which sets [showChrome] false). */
@androidx.compose.runtime.Composable
internal fun StatsScreenHost(
    screenModel: StatsScreenModel,
    success: StatsScreenState.Success,
    canonicalTitleId: TitleId?,
    paddingValues: androidx.compose.foundation.layout.PaddingValues,
    onNavigator: cafe.adriel.voyager.navigator.Navigator,
    showChrome: Boolean = true,
) {
    val context = LocalContext.current
    val navigator = onNavigator
            StatsScreenContent(
                state = success,
                paddingValues = paddingValues,
                onTabSelect = screenModel::selectTab,
                onSectionRetry = screenModel::retrySection,
                onRangeSelect = screenModel::selectRange,
                onPeriodMove = screenModel::movePeriod,
                onCustomRange = screenModel::setCustomRange,
                onMediaSelect = screenModel::selectMedia,
                onTitleFilterSelect = screenModel::selectTitleFilter,
                titleFilterLocked = canonicalTitleId != null,
                onProfileSelect = screenModel::selectProfile,
                onCharacterMetricSelect = screenModel::selectCharacterMetric,
                onIncludeLegacyChange = screenModel::setIncludeLegacy,
                onIncludeRereadsChange = screenModel::setIncludeRereads,
                onMaturityTiersSelect = screenModel::selectMaturityTiers,
                onProvenanceStatesSelect = screenModel::selectProvenanceStates,
                onTrendScaleSelect = screenModel::selectTrendScale,
                onTrendMetricSelect = screenModel::selectTrendMetric,
                onTitleTrendSelectionSelect = screenModel::selectTitleTrendSelection,
                onTitleSortSelect = screenModel::selectTitleSort,
                onTitleFilterChange = screenModel::updateTitleFilter,
                onCharacterSortSelect = screenModel::selectCharacterSort,
                onCharacterFilterChange = screenModel::updateCharacterFilter,
                onCharacterGridModeSelect = screenModel::selectCharacterGridMode,
                onCharacterLayoutSelect = screenModel::selectCharacterLayout,
                onCharacterCoverageTargetChange =
                screenModel::setCharacterCoverageTargetPercent,
                onCharacterSelectionChange = screenModel::setCharacterSelected,
                onCharacterSelectionClear = screenModel::clearCharacterSelection,
                onCharacterExport = screenModel::exportSelectedCharacters,
                onTitleSearch = screenModel::searchTitles,
                onCharacterSearch = screenModel::searchCharacters,
                onTitleSelect = screenModel::selectTitle,
                onTitleOpen = { title ->
                    val metadata = success.titleMetadata[title.titleId]
                    if (metadata?.linkState == StatsTitleLinkState.AVAILABLE) {
                        when (title.mediaKind) {
                            tachiyomi.domain.immersion.model.MediaKind.MANGA -> {
                                (title.libraryId ?: title.mediaId?.toLongOrNull())
                                    ?.let { openMangaTitleAsync(context, navigator, it) }
                            }
                            tachiyomi.domain.immersion.model.MediaKind.NOVEL -> Unit // Trim 3: no novel reader
                            tachiyomi.domain.immersion.model.MediaKind.VIDEO -> {
                                // Trim: no anime screen any more
                            }
                        }
                    }
                },
                onTitleManage = { title ->
                    navigator.push(StatsTitleMaintenanceScreen(title.titleId.value))
                },
                onTitleUnlink = screenModel::unlinkSelectedTitle,
                onTitleDeleteStats = { title ->
                    navigator.push(
                        StatsMaintenanceScreen(
                            initialTitleId = title.titleId.value,
                            initialAction = StatsMaintenanceInitialAction.DELETE_STATS,
                        ),
                    )
                },
                onTitleDeleteRawText = { title ->
                    navigator.push(
                        StatsMaintenanceScreen(
                            initialTitleId = title.titleId.value,
                            initialAction = StatsMaintenanceInitialAction.DELETE_RAW_TEXT,
                        ),
                    )
                },
                onTitleCaptureExclusionChange = screenModel::setSelectedTitleCaptureExcluded,
                onCharacterSelect = screenModel::selectCharacter,
                onSessionSelect = screenModel::selectSession,
                onSessionDelete = screenModel::deleteSession,
                onSessionRelinkPreview = screenModel::previewSessionRelink,
                onSessionRelinkPreviewClear = screenModel::clearSessionRelinkPreview,
                onSessionRelinkApply = screenModel::applySessionRelink,
                onLoadMoreTitles = screenModel::loadMoreTitles,
                onLoadMoreTitleSessions = screenModel::loadMoreTitleSessions,
                onLoadMoreTitleCompletedUnits = screenModel::loadMoreTitleCompletedUnits,
                onLoadMoreTitleSources = screenModel::loadMoreTitleSources,
                onLoadMoreCharacters = screenModel::loadMoreCharacters,
                onLoadMoreCharacterOccurrences = screenModel::loadMoreCharacterOccurrences,
                onLoadMoreSessions = screenModel::loadMoreSessions,
                onSaveGoal = screenModel::saveGoal,
                onArchiveGoal = screenModel::archiveGoal,
                onCheckInGoal = screenModel::checkInGoal,
                onAnkiRefresh = { AnkiInventorySyncJob.refreshNow(context) },
                onOpenMissingAnkiCharacters =
                screenModel::openMissingAnkiCharactersWorkbench,
                showChrome = showChrome,
            )
}

internal fun canonicalStatsTitleId(value: String?): TitleId? =
    value?.let { raw -> runCatching { TitleId(raw) }.getOrNull() }
