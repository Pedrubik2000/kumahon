package eu.kanade.tachiyomi.ui.glass.title

import chimahon.anilist.AniListClient
import chimahon.anilist.AniListLibraryEntry
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.RectangleShape
import androidx.core.net.toUri
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.category.components.ChangeCategoryDialog
import eu.kanade.domain.manga.model.hasCustomCover
import eu.kanade.presentation.manga.EditCoverAction
import eu.kanade.presentation.manga.components.MangaCoverDialog
import eu.kanade.tachiyomi.ui.manga.EditMangaDialog
import eu.kanade.tachiyomi.ui.manga.MangaCoverScreenModel
import eu.kanade.tachiyomi.util.system.toShareIntent
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.launch
import tachiyomi.core.common.preference.CheckboxState
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.manga.model.Manga
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassChip
import eu.kanade.presentation.glass.GlassIcon
import eu.kanade.presentation.glass.GlassPage
import eu.kanade.presentation.glass.GlassRail
import eu.kanade.presentation.glass.GlassToggle
import eu.kanade.presentation.glass.Pill
import eu.kanade.presentation.glass.StatusColours
import eu.kanade.presentation.glass.StatusPalette
import eu.kanade.presentation.glass.glassCard
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.glassDevice
import eu.kanade.presentation.util.isTabletUi
import eu.kanade.tachiyomi.data.anilist.AniListLibrary
import eu.kanade.tachiyomi.data.coverage.Coverage
import eu.kanade.tachiyomi.data.coverage.CoverageMatch
import eu.kanade.tachiyomi.data.download.RealDebridQueue
import eu.kanade.tachiyomi.data.mangadex.VolumeCovers
import eu.kanade.tachiyomi.ui.glass.downloads.GlassDownloads
import eu.kanade.tachiyomi.ui.glass.downloads.TitleGroup
import eu.kanade.tachiyomi.ui.glass.downloads.hatched
import eu.kanade.tachiyomi.ui.glass.manual.GlassManualScreen
import eu.kanade.tachiyomi.ui.glass.manual.GlassTorrentScreen
import eu.kanade.tachiyomi.ui.glass.statusLabel
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import tachiyomi.core.common.i18n.stringResource
import eu.kanade.domain.ui.UiPreferences
import tachiyomi.i18n.MR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import java.io.File
import kotlin.math.roundToInt

/** Glass title page (canvas `Title2-B`) of one AniList media, whatever is on the tablet. */
class GlassTitleScreen(private val mediaId: Long) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val uriHandler = LocalUriHandler.current
        val model = rememberScreenModel { GlassTitleScreenModel(mediaId) }
        val linksModel = rememberScreenModel(tag = "links") { TitleLinksModel(mediaId) }
        val links by linksModel.links.collectAsStateWithLifecycle()

        val entry by model.entry.collectAsStateWithLifecycle()
        val load by model.load.collectAsStateWithLifecycle()
        val local = load.local
        val localReady = load.ready
        val markedUnread by model.markedUnread.collectAsState()
        val rows by model.rows.collectAsStateWithLifecycle()
        val sources by model.sources.collectAsStateWithLifecycle()
        val coverage by model.coverage.collectAsStateWithLifecycle()
        val chosenId by model.chosen.collectAsStateWithLifecycle()
        val covers by model.covers.collectAsStateWithLifecycle()
        val localCovers by model.localCovers.collectAsStateWithLifecycle()
        val message by model.message.collectAsStateWithLifecycle()
        val nearbyView by model.nearby.collectAsStateWithLifecycle()
        val volumeSave by model.volumeSave.collectAsStateWithLifecycle()
        val savedVolumes by model.savedVolumes.collectAsStateWithLifecycle()
        val fillGapsPref = remember { model.downloadPreferences.realDebridFillGaps() }
        val fillGaps by fillGapsPref.collectAsState()
        val hideUnreadPref = remember { Injekt.get<UiPreferences>().glassHideUnreadCovers() }
        val hideUnread by hideUnreadPref.collectAsState()
        eu.kanade.tachiyomi.util.TimeToReady("title page (AniList + volumes)", entry != null && local != null)
        eu.kanade.tachiyomi.util.TimeToReady("title page sources", coverage.isNotEmpty())

        val volumes = local?.volumes.orEmpty()
        val here = volumes.map { it.number }.toSet()
        val active = remember(rows) { GlassTitleState.active(rows) }
        val inOrder = remember(coverage, sources) { CoverageMatch.ordered(coverage.values, sources.map { it.id }) }
        val count = GlassTitleState.volumeCount(entry?.volumes, coverage.values, volumes)
        val chosen = chosenId ?: GlassTitleState.defaultSource(inOrder)
        val order = GlassTitleState.fetchOrder(inOrder, chosen, fillGaps)
        val missing = GlassTitleState.missing(count, volumes, active)
        val fetchable = GlassTitleState.fetchable(missing, order)
        LaunchedEffect(localReady, missing) { if (localReady) model.askNearby(missing.toSet()) }
        val nearbyHas = nearbyView?.volumes.orEmpty().filterKeys { it in missing }
        val nearbyFor = { sourceId: Long, v: Int -> nearbyHas[v]?.takeIf { model.nearbyFirst(sourceId) } }
        // only volumes 1..AniList's total can be resumed (cells and counts keep every file)
        val pace = eu.kanade.tachiyomi.data.pace.Pace
        val limits by pace.all.collectAsStateWithLifecycle()
        val now by pace.now.collectAsStateWithLifecycle()
        val paused = limits[mediaId]?.locked(now) == true
        val primary = GlassTitleState.primary(
            GlassTitleState.inRange(volumes, entry?.volumes ?: 0),
            entry?.progressVolumes ?: 0,
            count,
            active.keys,
            markedUnread.mapNotNullTo(mutableSetOf()) { it.toLongOrNull() },
        )
        val continueAction = if (paused && primary is Primary.Resume) Primary.None else primary
        val current = when (primary) {
            is Primary.Resume -> primary.volume.number
            is Primary.Fetch -> primary.volume
            Primary.None -> null
        }
        val cells = GlassTitleState.cells(
            count,
            volumes,
            active,
            readUpTo = savedVolumes,
            totalKnown = (entry?.volumes ?: 0) > 0,
            // the Downloads page's rule: a failed, not cancelled row's volumes not here and not queued again
            failed = remember(rows, here) { TitleGroup(mediaId, rows, here).failedVolumes.toSet() },
            markedUnread = markedUnread.mapNotNullTo(mutableSetOf()) { it.toLongOrNull() },
        )
        val failed = rows.filter { r ->
            r.state == RealDebridQueue.State.FAILED && r.reason != "Cancelled" &&
                r.volumes.any { it !in here && it !in active }
        }
        val colours = StatusPalette.current() // read once per screen, passed down
        // until the local files are known (~0.2 s) the parts built from them would say "not on this device": they keep their place, invisible
        val shown by animateFloatAsState(if (localReady) 1f else 0f, tween(if (localReady) 120 else 0), label = "local")
        val localAlpha = Modifier.alpha(shown)
        val sourceName = { id: Long -> sources.firstOrNull { it.id == id }?.name ?: coverage[id]?.sourceName.orEmpty() }

        // Select mode (canvas kumahon-volume-actions C): pick volumes, then Read / Unread / Mark / Get / Delete files
        // (a delete removes files only: rows, read marks and AniList stay)
        val readUpTo = savedVolumes
        val reading = (primary as? Primary.Resume)?.volume?.number
        val board = VolumeBoard(cells, reading, readUpTo)
        val locked = board.locked
        var selecting by remember { mutableStateOf(false) }
        var picked by remember { mutableStateOf(emptySet<Int>()) }
        var ranging by remember { mutableStateOf(false) }
        var rangeFrom by remember { mutableStateOf<Int?>(null) }
        val pickedNow = board.picked(picked)
        val deletable = board.deletable(pickedNow)
        val gettable = board.gettable(pickedNow)
        val pickedHere = cells.filter { it.number in pickedNow && it.local != null }
        var pickedBytes by remember { mutableLongStateOf(0L) }
        LaunchedEffect(deletable, local) { pickedBytes = if (deletable.isEmpty()) 0L else model.sizeOf(deletable) }
        val readNow = board.selectRead
        var readBytes by remember { mutableLongStateOf(model.readBytes) }
        LaunchedEffect(readNow, local) { readBytes = (if (readNow.isEmpty()) 0L else model.sizeOf(readNow)).also { model.readBytes = it } }
        var deleteAsk by remember { mutableStateOf<Set<Int>?>(null) }
        var sheetBytes by remember { mutableLongStateOf(0L) }
        LaunchedEffect(deleteAsk, local) { sheetBytes = deleteAsk?.let { model.sizeOf(board.deletable(it)) } ?: 0L }
        val leaveSelect = {
            selecting = false
            picked = emptySet()
            ranging = false
            rangeFrom = null
        }
        var dialog by remember { mutableStateOf<TitleDialog?>(null) }
        val scope = rememberCoroutineScope()

        var confirm by remember { mutableStateOf<List<Int>?>(null) }
        /** Any fetch, a single volume too: the confirm dialog first (what it adds, from which source). */
        val request = { vols: List<Int> ->
            if (GlassTitleState.plan(vols, order).isEmpty()) {
                model.message.value = context.stringResource(MR.strings.glass_title_no_source, CoverageMatch.ranges(vols))
            } else if (model.downloadPreferences.realDebridToken().get().isBlank()) {
                // no Real-Debrid key: a Fetch can only fail, so go to the by-hand page
                navigator.push(GlassManualScreen(mediaId, vols, here.toList()))
            } else {
                confirm = vols
            }
            Unit
        }
        val openVolume = { v: LocalVolume ->
            local?.let { context.startActivity(ReaderActivity.newIntent(context, it.manga.id, v.chapterId)) }
            Unit
        }

        val actions = VolumeActions(
            open = openVolume,
            readUpTo = { n -> model.setRead(board.upTo(n), true) },
            setRead = { v, read -> model.setRead(listOf(v.number), read) },
            bookmark = { v -> model.setBookmark(listOf(v.number), !v.bookmark) },
            delete = { n -> deleteAsk = setOf(n) },
            selectMore = { n ->
                selecting = true
                picked = if (n in locked) emptySet() else setOf(n)
            },
            locked = locked,
            size = { n -> model.sizeOf(setOf(n)) },
        )
        /** A tap on a cover in Select mode: toggles it, or (Range) sets the first, then the last. */
        val toggle = toggle@{ n: Int ->
            if (n in locked) return@toggle
            val from = rangeFrom
            if (!ranging) {
                picked = if (n in pickedNow) pickedNow - n else pickedNow + n
            } else if (from == null) {
                rangeFrom = n
            } else {
                picked = pickedNow + board.range(from, n)
                ranging = false
                rangeFrom = null
            }
        }
        val selectOf = { cell: VolumeCell ->
            if (selecting) CellSelect(cell.number in pickedNow, cell.number in locked && cell.local != null) else null
        }
        val selectActions: @Composable () -> Unit = {
            SelectActions(
                hasLocal = pickedHere.isNotEmpty(),
                allMarked = pickedHere.all { it.local?.bookmark == true },
                canGet = gettable.isNotEmpty(),
                canDelete = deletable.isNotEmpty(),
                onRead = { model.setRead(pickedHere.map { it.number }, true); leaveSelect() },
                onUnread = { model.setRead(pickedHere.map { it.number }, false); leaveSelect() },
                onMark = {
                    model.setBookmark(pickedHere.map { it.number }, !pickedHere.all { it.local?.bookmark == true })
                    leaveSelect()
                },
                onGet = { request(gettable); leaveSelect() },
                onDelete = { deleteAsk = deletable },
            )
        }
        /** The grid's header: "N volumes" with Delete read / Select / Fetch, or Select mode's toolbar. */
        val volumesHeader: @Composable (Boolean) -> Unit = { phone ->
            if (selecting) {
                SelectBar(
                    title = stringResource(MR.strings.glass_title_n_selected, pickedNow.size) +
                        if (pickedBytes > 0) " · ${GlassTitleState.sizeText(pickedBytes)}" else "",
                    onClose = leaveSelect,
                    actions = if (phone) null else selectActions,
                    picks = {
                        PickRow(
                            board, pickedNow, ranging, rangeFrom,
                            onPick = { picked = it; ranging = false; rangeFrom = null },
                            onRange = { ranging = !ranging; rangeFrom = null },
                        )
                    },
                )
            } else {
                val pills: @Composable () -> Unit = {
                    if (readNow.isNotEmpty() && readBytes > 0) { // no "0 MB" while the size is counted
                        Pill(
                            stringResource(MR.strings.glass_title_delete_read, GlassTitleState.sizeText(readBytes)),
                            onClick = { deleteAsk = readNow },
                            small = true,
                        )
                    }
                    if (cells.isNotEmpty()) {
                        Pill(stringResource(MR.strings.glass_title_select), onClick = { selecting = true }, icon = "check", small = true)
                    }
                    if (localReady && fetchable.isNotEmpty()) {
                        // ponytail: no size: Coverage keeps links, not the link texts that carry sizes (X3DL)
                        Pill(
                            stringResource(MR.strings.glass_title_fetch_n, fetchable.size),
                            onClick = { request(fetchable) },
                            icon = "download",
                            small = true,
                        )
                    }
                }
                if (phone) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(MR.strings.glass_n_volumes, count), fontSize = Glass.heading, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { pills() }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(stringResource(MR.strings.glass_n_volumes, count), fontSize = Glass.heading, fontWeight = FontWeight.SemiBold)
                        // only the states on this page
                        StatusLegend(
                            Modifier.weight(1f).then(localAlpha),
                            cover = entry?.let { it.coverLarge ?: it.cover },
                            colours = colours,
                            oneLine = true,
                            present = GlassTitleState.legendStates(cells),
                            readHere = cells.any { it.state == VolState.READ && it.local != null },
                        )
                        pills()
                    }
                }
            }
        }

        val manga = local?.manga
        val aniListUrl = AniListClient.mangaUrl(mediaId)
        val topRow: @Composable () -> Unit = {
            TopRow(
                onBack = { navigator.pop() },
                onRefresh = model::refreshSources,
                hideUnread = hideUnread,
                onToggleHideUnread = { hideUnreadPref.set(!hideUnread) },
                more = listOfNotNull(
                    manga?.let {
                        MR.strings.glass_title_edit_info to {
                            scope.launch { model.freshManga()?.let { dialog = TitleDialog.EditInfo(it) } }
                            Unit
                        }
                    },
                    manga?.let { MR.strings.glass_title_change_cover to { dialog = TitleDialog.Cover(it.id) } },
                    manga?.let {
                        MR.strings.action_edit_categories to {
                            scope.launch { model.categorySelection()?.let { dialog = TitleDialog.Categories(it) } }
                            Unit
                        }
                    },
                    MR.strings.action_share to {
                        runCatching { context.startActivity(aniListUrl.toUri().toShareIntent(context, type = "text/plain")) }
                        Unit
                    },
                    MR.strings.action_open_in_browser to { uriHandler.openUri(aniListUrl) },
                ),
            )
        }

        val paceBlock: @Composable () -> Unit = {
            val e = entry
            if (e != null) {
                GlassPaceSection(e)
            }
        }

        val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        val readingStore = eu.kanade.tachiyomi.data.pace.Pace.reading
        val choices by readingStore.titles.collectAsStateWithLifecycle()
        val showChapters = choices[mediaId]?.chapters == true
        androidx.compose.runtime.LaunchedEffect(mediaId, local?.manga?.id) { seedMode(mediaId, local?.manga?.id) }
        val chapterResume by androidx.compose.runtime.produceState<ChapterResume?>(null, mediaId, local?.manga?.id, showChapters) {
            value = null
            if (!showChapters) return@produceState
            lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                chapterResumeChanges(mediaId, local?.manga?.id).collect { value = it }
            }
        }
        val openChapter: (ChapterResume) -> Unit = { resume ->
            scope.launch {
                val current = chapterResume(mediaId, local?.manga?.id) ?: resume
                context.startActivity(ReaderActivity.newIntent(context, current.mangaId, current.chapterId))
            }
        }
        val heroButtons: @Composable () -> Unit = {
            if (showChapters) chapterResume?.takeUnless { paused }?.let { resume ->
                Pill(
                    stringResource(MR.strings.glass_chapters_resume, resume.number, resume.page),
                    onClick = { openChapter(resume) },
                    modifier = Modifier.fillMaxWidth(),
                    primary = true,
                    icon = "play",
                    centered = true,
                )
            } else Box(localAlpha) { when (val primary = continueAction) {
                is Primary.Resume -> Pill(
                    stringResource(MR.strings.glass_title_resume, primary.volume.number, primary.volume.lastPageRead + 1),
                    onClick = { openVolume(primary.volume) },
                    modifier = Modifier.fillMaxWidth(),
                    primary = true,
                    icon = "play",
                    centered = true,
                )
                is Primary.Fetch -> if (entry != null) {
                    Pill(
                        stringResource(MR.strings.glass_title_fetch_vol, primary.volume),
                        onClick = { request(listOf(primary.volume)) },
                        modifier = Modifier.fillMaxWidth(),
                        primary = true,
                        icon = "download",
                        centered = true,
                    )
                }
                Primary.None -> Unit
            } }
            if (entry != null) {
                if (GlassTitleState.onHome(entry?.status)) {
                    Pill(stringResource(MR.strings.glass_title_on_home), onClick = {}, modifier = Modifier.fillMaxWidth(), icon = "check", centered = true)
                } else {
                    Pill(stringResource(MR.strings.glass_title_add_home), onClick = model::addToHome, modifier = Modifier.fillMaxWidth(), icon = "plus", centered = true)
                }
            }
            paceBlock()
        }
        /** [compact] (portrait tablet): the cover small at the left, title and buttons at its right; else the left column. */
        val header: @Composable (Boolean) -> Unit = { compact ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                topRow()
                if (compact) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        HeroCover(entry, Modifier.width(170.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            HeroTitle(entry, fallbackTitle = local?.manga?.title)
                            heroButtons()
                        }
                    }
                } else {
                    HeroCover(entry)
                    heroButtons()
                    HeroTitle(entry, fallbackTitle = local?.manga?.title)
                }
            }
        }

        val phone = !isTabletUi()
        val canBrowse = !entry?.native.isNullOrBlank() && !selecting
        val chapterRows = if (canBrowse && showChapters) chapterLines(entry!!, covers, localCovers) else null
        val sourcePart: @Composable () -> Unit = {
            // while a volume is neither on the device nor queued; or a source needs a visit; or none is on
            val visit = sources.firstOrNull { coverage[it.id]?.state == Coverage.State.NEEDS_VISIT }
            // the next volume is out but in no source (cached coverage, any age): Home's "waiting for a source"
            val waitingFor = entry?.let { e ->
                val read = maxOf(volumes.count { it.read }, e.progressVolumes) // as Home counts it
                eu.kanade.tachiyomi.ui.glass.SourceWaiting.waitingFor(
                    left = count - read,
                    next = eu.kanade.tachiyomi.ui.glass.SourceWaiting.nextToRead(volumes.map { it.number.toDouble() }, volumes.map { it.read }, e.progressVolumes, read),
                    unreadHere = eu.kanade.tachiyomi.ui.glass.SourceWaiting.hasUnreadHere(volumes.map { it.number.toDouble() }, volumes.map { it.read }, read),
                    cachedMax = coverage.values.mapNotNull { c -> c.volumes.keys.maxOrNull()?.takeIf { c.state == Coverage.State.FOUND && it > 0 } }.maxOrNull(),
                )
            }
            val note = when {
                !localReady -> null
                waitingFor != null && visit == null -> stringResource(MR.strings.glass_title_waiting_for_source, waitingFor)
                missing.isNotEmpty() -> if (phone) "" else stringResource(MR.strings.glass_title_missing_ranges, CoverageMatch.ranges(missing)) // the phone's card says it
                visit != null -> "${visit.name} ${stringResource(MR.strings.glass_title_needs_visit)}"
                sources.isEmpty() -> stringResource(MR.strings.glass_title_no_sources)
                else -> null
            }
            if (entry != null && note != null) {
                SourceBar(
                    note = note,
                    from = (NearbyLines.allFromDevice(fetchable, GlassTitleState.plan(fetchable, order), nearbyFor) ?: chosen?.let(sourceName))
                        ?.takeIf { it.isNotEmpty() && missing.isNotEmpty() },
                    rows = sources.filter { coverage[it.id]?.state != Coverage.State.NOT_FOUND }.let { shown -> shown.map { s ->
                        val c = coverage[s.id]
                        val found = GlassTitleState.showBoxes(c)
                        SourceRow(
                            label = "${s.name} · " + if (found) GlassTitleState.haveRanges(c!!.volumes.keys, count) else stateText(c, count),
                            selected = s.id == chosen,
                            onClick = {
                                if (found) {
                                    model.chosen.value = s.id
                                } else if (c?.state == Coverage.State.NEEDS_VISIT) {
                                    navigator.push(WebViewScreen(url = s.getHomeUrl(), initialTitle = s.name, sourceId = s.id))
                                }
                            },
                        )
                    }.let { web ->
                        val at = NearbyLines.rank(model.downloadPreferences.realDebridSourceOrder().get(), shown.map { it.id }).coerceIn(0, web.size)
                        web.take(at) + nearbySourceRows(nearbyView, nearbyHas, count) + web.drop(at)
                    } },
                    noSources = sources.isEmpty(),
                    fillGaps = fillGaps,
                    onFillGaps = { fillGapsPref.set(it) },
                    onRefresh = model::refreshSources,
                )
            }
        }

        val left: @Composable () -> Unit = {
            header(false)
        }

        val aniListBlock: @Composable () -> Unit = {
            Column {
                if (entry != null) {
                    AniListPanel(
                        entry = entry!!,
                        message = message,
                        onStatus = model::setStatus,
                        onStars = model::setStars,
                        volumeMax = GlassTitleState.volumeSliderMax(entry!!.volumes, entry!!.progressVolumes, volumes),
                        volumeSave = volumeSave,
                        onVolume = model::setVolume,
                        onVolumeOpen = model::resetVolumeSave,
                        onVolumeFlush = model::flushVolume,
                        onOpen = { uriHandler.openUri(AniListClient.mangaUrl(mediaId)) },
                        source = { if (chapterRows == null) sourcePart() },
                    )
                } else {
                    Text(stringResource(MR.strings.glass_title_unknown), color = Glass.secondary, fontSize = Glass.body)
                }
                if (phone) paceBlock()
                if (canBrowse) {
                    Spacer(Modifier.height(12.dp))
                    ChapterTabs(showChapters) { readingStore.mode(mediaId, it) }
                }
            }
        }
        val aniList: LazyGridScope.() -> Unit = {
            fullSpan { aniListBlock() }
        }

        val linksRows: @Composable (eu.kanade.tachiyomi.ui.glass.discover.TitleLinks, Boolean) -> Unit = { l, onPhone ->
            TitleLinksRows(
                links = l,
                phone = onPhone,
                onTitle = { openLinked(context, navigator, it) },
                onStaff = { navigator.push(GlassStaffScreen(it.id, it.name, it.image, l.adultAllowed)) },
                onMoreStaff = linksModel::moreStaff,
                modifier = Modifier.padding(top = 28.dp),
            )
        }

        val volumeGrid: LazyGridScope.() -> Unit = {
            fullSpan { volumesHeader(false) }
            if (localReady) failed.forEach { r ->
                fullSpan { FailedRow(r, here, active.keys, request) }
            }
            items(cells, key = { it.number }) { cell ->
                VolumeCellView(
                    modifier = localAlpha,
                    cell = cell,
                    nearby = nearbyHas[cell.number],
                    localCover = localCovers[cell.number],
                    // a cover shows once the volume is read or started
                    hidden = hideUnread && cell.state != VolState.READ &&
                        cell.local?.let { it.read || it.lastPageRead > 0 } != true,
                    cover = covers[cell.number],
                    seriesCover = entry?.let { it.coverLarge ?: it.cover },
                    colours = colours,
                    current = cell.number == current,
                    onOpen = openVolume,
                    onFetch = { request(listOf(cell.number)) },
                    onCancel = { model.cancel(cell.number) },
                    actions = actions,
                    select = selectOf(cell),
                    onToggle = { toggle(cell.number) },
                )
            }
            if (selecting) fullSpan {
                val missingRead = GlassTitleState.readNotHere(cells)
                val note = listOfNotNull(
                    when (missingRead.size) {
                        0 -> null
                        1 -> stringResource(MR.strings.glass_title_note_missing_one, missingRead.first())
                        else -> stringResource(MR.strings.glass_title_note_missing, CoverageMatch.ranges(missingRead))
                    },
                    reading?.let { stringResource(MR.strings.glass_title_note_reading, it) },
                ).joinToString(" ")
                if (note.isNotEmpty()) Text(note, color = Glass.secondary, fontSize = Glass.caption)
            }
        }
        val titleGrid: LazyGridScope.() -> Unit = {
            if (chapterRows == null) volumeGrid(this) else {
                items(chapterRows, key = { it.key }, span = { GridItemSpan(maxLineSpan) }) { it.draw() }
            }
            links?.takeUnless { it.isEmpty }?.let { l -> fullSpan { linksRows(l, false) } }
        }

        GlassPage {
            if (!phone) entry?.banner?.let { banner ->
                AsyncImage(
                    model = banner,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = 0.35f,
                    modifier = Modifier.fillMaxWidth().height(300.dp),
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .background(Brush.verticalGradient(listOf(Glass.page.copy(alpha = 0.3f), Glass.page))),
                )
            }
            if (phone) GlassPhoneTitle(
                entry = entry,
                fallbackTitle = local?.manga?.title,
                primary = continueAction,
                current = current,
                count = count,
                cells = cells,
                localCovers = localCovers,
                covers = covers,
                hideUnread = hideUnread,
                missing = missing,
                fetchable = fetchable,
                failed = failed,
                here = here,
                active = active.keys,
                colours = colours,
                unavailable = GlassTitleState.unavailable(coverage, sources.map { it.id }, count) - nearbyHas.keys,
                nearby = nearbyHas,
                topRow = topRow,
                // the dock (~88 dp) and the navigation bar cover the end of the list while it shows
                bottomPadding = if (selecting && pickedNow.isNotEmpty()) 96.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp,
                volumesHeader = { volumesHeader(true) },
                onHome = GlassTitleState.onHome(entry?.status),
                onAddHome = model::addToHome,
                onOpen = openVolume,
                onFetch = request,
                onByHand = { navigator.push(GlassManualScreen(mediaId, missing, here.toList())) },
                onCancel = model::cancel,
                actions = actions,
                select = selectOf,
                onToggle = toggle,
                bar = aniListBlock,
                chapterRows = chapterRows,
                chapterResume = chapterResume.takeIf { showChapters && !paused },
                onChapter = openChapter,
                links = { links?.let { linksRows(it, true) } },
            ) else BoxWithConstraints(
                Modifier.fillMaxSize().padding(start = if (phone) 16.dp else 108.dp, end = if (phone) 16.dp else 32.dp),
            ) {
                val grid = @Composable { modifier: Modifier, portrait: Boolean ->
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(88.dp),
                        modifier = modifier,
                        contentPadding = PaddingValues(top = 24.dp, bottom = 32.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (portrait) {
                            // header → AniList + sources bar → volumes
                            fullSpan { header(true) }
                            aniList(this)
                        } else {
                            aniList(this)
                        }
                        titleGrid(this)
                    }
                }
                if (maxWidth >= 900.dp && maxWidth >= maxHeight) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(42.dp)) {
                        Box(
                            Modifier
                                .width(230.dp)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .padding(top = 24.dp, bottom = 32.dp),
                        ) { left() }
                        grid(Modifier.weight(1f).fillMaxHeight(), false)
                    }
                } else {
                    // portrait: one scrolling column
                    grid(Modifier.fillMaxSize(), true)
                }
            }
            // Select mode on a phone: the actions sit in a dock at the bottom (the tablet has them in the header)
            if (selecting && phone && pickedNow.isNotEmpty()) Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(16.dp)
                    .clip(RectangleShape)
                    .background(Glass.panel)
                    .border(1.dp, Glass.line, RectangleShape)
                    .padding(10.dp),
            ) { selectActions() }
            deleteAsk?.let { goes ->
                DeleteSheet(
                    board = board,
                    goes = goes,
                    bytes = sheetBytes,
                    onlyHere = board.readOnlyHere(goes),
                    onCancel = { deleteAsk = null },
                    onConfirm = {
                        val chosenVolumes = board.deletable(goes)
                        deleteAsk = null
                        leaveSelect()
                        // runs in the model's scope: leaving the page does not cancel it half-way
                        model.deleteVolumes(chosenVolumes) { r ->
                            if (r.deleted == 0 && r.failed == 0) return@deleteVolumes // no files found: nothing to say
                            val sizeText = GlassTitleState.sizeText(r.freed)
                            val done = when {
                                r.deleted == 0 && r.failed > 0 -> null
                                r.deleted == 1 -> context.stringResource(MR.strings.glass_title_deleted_one, sizeText)
                                else -> context.stringResource(MR.strings.glass_title_deleted, r.deleted, sizeText)
                            }
                            val failedText = if (r.failed > 0) context.stringResource(MR.strings.glass_title_delete_failed, r.failed) else null
                            Toast.makeText(context, listOfNotNull(done, failedText).joinToString(" · "), Toast.LENGTH_LONG).show()
                        }
                    },
                )
            }
            if (!phone) GlassRail(
                active = "none",
                onSelect = {
                    eu.kanade.tachiyomi.ui.glass.GlassHomeScreen.show(it)
                    navigator.popUntilRoot()
                },
                modifier = Modifier.padding(start = 20.dp, top = 24.dp),
            )
        }

        when (val d = dialog) {
            null -> Unit
            is TitleDialog.EditInfo -> EditMangaDialog(
                manga = d.manga,
                coverRatio = remember { mutableFloatStateOf(1f) },
                onDismissRequest = { dialog = null },
                onPositiveClick = model::updateInfo,
            )
            is TitleDialog.Categories -> ChangeCategoryDialog(
                initialSelection = d.selection,
                onDismissRequest = { dialog = null },
                onConfirm = { include, _ -> model.setCategories(include) },
            )
            is TitleDialog.Cover -> {
                val sm = rememberScreenModel { MangaCoverScreenModel(d.mangaId) }
                val coverManga by sm.state.collectAsStateWithLifecycle()
                val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                    if (uri != null) sm.editCover(context, uri)
                }
                coverManga?.let {
                    MangaCoverDialog(
                        manga = it,
                        snackbarHostState = sm.snackbarHostState,
                        isCustomCover = remember(it) { it.hasCustomCover() },
                        onShareClick = { sm.shareCover(context) },
                        onSaveClick = { sm.saveCover(context) },
                        onEditClick = { action ->
                            when (action) {
                                EditCoverAction.EDIT -> pick.launch("image/*")
                                EditCoverAction.DELETE -> sm.deleteCustomCover(context)
                            }
                        },
                        onDismissRequest = { dialog = null },
                    )
                }
            }
        }

        confirm?.let { vols ->
            FetchDialog(
                lines = NearbyLines.lines(GlassTitleState.plan(vols, order), here, nearbyFor),
                sourceName = sourceName,
                onConfirm = {
                    if (!model.fetch(vols, order)) {
                        model.message.value =
                            context.stringResource(MR.strings.glass_title_no_source, CoverageMatch.ranges(vols))
                    }
                    confirm = null
                },
                onDismiss = { confirm = null },
                onByHand = {
                    confirm = null
                    navigator.push(GlassManualScreen(mediaId, vols, here.toList()))
                },
                onTorrent = {
                    confirm = null
                    navigator.push(GlassTorrentScreen(mediaId, vols, here.toList()))
                },
            )
        }
    }
}

/** The classic dialogs the "More" menu opens over the page. */
private sealed interface TitleDialog {
    data class EditInfo(val manga: Manga) : TitleDialog
    data class Categories(val selection: ImmutableList<CheckboxState<Category>>) : TitleDialog
    data class Cover(val mangaId: Long) : TitleDialog
}

private fun LazyGridScope.fullSpan(content: @Composable () -> Unit) {
    item(span = { GridItemSpan(maxLineSpan) }) { content() }
}

@Composable
internal fun TopRow(
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    hideUnread: Boolean,
    onToggleHideUnread: () -> Unit,
    showHideUnread: Boolean = true,
    /** The title-level actions after the two above: Edit info, Change cover, Categories, Migrate, Share, Open in browser. */
    more: List<Pair<StringResource, () -> Unit>> = emptyList(),
) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Pill(stringResource(MR.strings.glass_back), onClick = onBack, icon = "chevLeft", small = true)
        Spacer(Modifier.weight(1f))
        Box {
            Pill(stringResource(MR.strings.glass_more), onClick = { open = true }, small = true, trailingIcon = "chevDown")
            GlassMenu(open, { open = false }) {
                MenuItem(stringResource(MR.strings.glass_title_refresh_sources)) {
                    open = false
                    onRefresh()
                }
                if (showHideUnread) MenuItem(
                    stringResource(
                        if (hideUnread) MR.strings.glass_title_show_unread_covers else MR.strings.glass_title_hide_unread_covers,
                    ),
                ) {
                    open = false
                    onToggleHideUnread()
                }
                more.forEach { (label, action) ->
                    MenuItem(stringResource(label)) {
                        open = false
                        action()
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroCover(entry: AniListLibraryEntry?, modifier: Modifier = Modifier.fillMaxWidth()) {
    AsyncImage(
        model = entry?.let { it.coverLarge ?: it.cover },
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.aspectRatio(2f / 3f).clip(RectangleShape).background(Glass.panel),
    )
}

@Composable
private fun HeroTitle(entry: AniListLibraryEntry?, fallbackTitle: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            entry?.let { it.native ?: it.romaji ?: it.english } ?: fallbackTitle.orEmpty(),
            fontSize = Glass.label,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
        )
        val line = titleMetaLine(entry)
        if (line.isNotEmpty()) Text(line, color = Glass.secondary, fontSize = Glass.caption)
    }
}

/** "18 vols · Finished · 2023", shared by the tablet Heading and the phone hero. */
@Composable
internal fun titleMetaLine(entry: AniListLibraryEntry?): String {
    val status = when (entry?.mediaStatus) {
        "FINISHED" -> stringResource(MR.strings.glass_title_finished)
        "RELEASING" -> stringResource(MR.strings.glass_title_releasing)
        "HIATUS" -> stringResource(MR.strings.glass_title_hiatus)
        "CANCELLED" -> stringResource(MR.strings.glass_title_cancelled)
        "NOT_YET_RELEASED" -> stringResource(MR.strings.glass_title_unreleased)
        else -> null
    }
    return listOfNotNull(
        entry?.volumes?.let { stringResource(MR.strings.glass_title_vols, it) },
        status,
        entry?.year?.toString(),
    ).joinToString(" · ")
}

@Composable
private fun stateText(c: Coverage?, count: Int): String {
    if (c == null) return stringResource(MR.strings.glass_title_checking)
    return stateTextOf(c, count)
}

@Composable
private fun stateTextOf(c: Coverage, count: Int): String = when (c.state) {
    Coverage.State.NOT_FOUND -> stringResource(MR.strings.glass_title_not_on_source)
    Coverage.State.NEEDS_VISIT -> stringResource(MR.strings.glass_title_needs_visit)
    Coverage.State.ERROR -> stringResource(MR.strings.glass_title_error, c.message.orEmpty())
    Coverage.State.FOUND -> {
        val has = c.volumes.keys
        if (has.isEmpty()) {
            stringResource(MR.strings.glass_title_no_numbers)
        } else {
            GlassTitleState.missingLine(has, count) ?: stringResource(MR.strings.glass_title_all, count)
        }
    }
}

@Composable
private fun AniListPanel(
    entry: AniListLibraryEntry,
    message: String?,
    onStatus: (String) -> Unit,
    onStars: (Int) -> Unit,
    volumeMax: Int,
    volumeSave: GlassTitleScreenModel.VolumeSave,
    onVolume: (n: Int, debounce: Boolean) -> Unit,
    onVolumeOpen: () -> Unit,
    onVolumeFlush: () -> Unit,
    onOpen: () -> Unit,
    /** The missing-volumes part at the bar's right end (empty when nothing is missing). */
    source: @Composable () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var volumeOpen by remember { mutableStateOf(false) }
    val stars = GlassTitleState.stars(entry.score)
    // leaving the page within the debounce still sends the last -/+ tap
    val flush by rememberUpdatedState(onVolumeFlush)
    DisposableEffect(Unit) { onDispose { flush() } }
    val volumeChip: @Composable () -> Unit = {
        Box {
            GlassChip(
                stringResource(MR.strings.glass_title_on_anilist, entry.progressVolumes),
                selected = false,
                onClick = {
                    onVolumeOpen()
                    volumeOpen = true
                },
                icon = "chevDown",
            )
            if (volumeOpen) {
                VolumePopover(entry, volumeMax, volumeSave, onVolume) {
                    volumeOpen = false
                    onVolumeFlush()
                }
            }
        }
    }
    // layout A "One slim bar": AniList mark, status, volume, stars | the missing part; it wraps on a phone
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 760.dp
        val controls: @Composable (Modifier) -> Unit = { m ->
            FlowRow(m, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    Modifier.height(44.dp).clickable(onClick = onOpen),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("AniList", color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.ExtraBold)
                    GlassIcon("external", size = 14.dp, tint = Glass.secondary, contentDescription = stringResource(MR.strings.glass_title_open_anilist))
                }
                Box(Modifier.height(44.dp), contentAlignment = Alignment.CenterStart) {
                    GlassChip(
                        if (entry.status in GlassTitleState.statuses) {
                            statusLabel(entry.status)
                        } else {
                            stringResource(MR.strings.glass_title_not_on_list)
                        },
                        selected = false,
                        onClick = { open = true },
                        icon = "chevDown",
                    )
                    GlassMenu(open, { open = false }) {
                        GlassTitleState.statuses.forEach { s ->
                            MenuItem(statusLabel(s), selected = s == entry.status) {
                                open = false
                                if (s != entry.status) onStatus(s)
                            }
                        }
                    }
                }
                Box(Modifier.height(44.dp), contentAlignment = Alignment.CenterStart) { volumeChip() }
                Row {
                    (1..5).forEach { k ->
                        val label = stringResource(MR.strings.glass_title_stars, k)
                        Box(Modifier.size(44.dp).clickable { onStars(k) }, contentAlignment = Alignment.Center) {
                            GlassIcon(if (k <= stars) "star" else "starOutline", size = 20.dp, tint = Glass.ink, contentDescription = label)
                        }
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth()) {
            if (wide) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    controls(Modifier.weight(1f))
                    Box(Modifier.widthIn(max = 460.dp)) { source() }
                }
            } else {
                controls(Modifier.fillMaxWidth())
                source()
            }
            // the save / error line (it sat between the chips and the stars)
            if (!message.isNullOrEmpty()) {
                Text(message, color = Glass.secondary, fontSize = Glass.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private class SourceRow(val label: String, val selected: Boolean, val onClick: () -> Unit)

@Composable
private fun nearbySourceRows(view: NearbyView?, has: Map<Int, String>, count: Int): List<SourceRow> = when {
    view == null -> emptyList()
    view.paired.isEmpty() -> listOf(SourceRow(stringResource(MR.strings.glass_title_nearby_none_paired), false) {})
    view.reachable.isEmpty() -> listOf(SourceRow(stringResource(MR.strings.glass_title_nearby_not_open, view.paired.joinToString()), false) {})
    has.isEmpty() -> listOf(SourceRow(stringResource(MR.strings.glass_title_nearby_has_none, view.reachable.joinToString()), false) {})
    else -> has.entries.groupBy({ it.value }, { it.key }).map { (device, vols) ->
        SourceRow("$device · ${GlassTitleState.haveRanges(vols.toSet(), count)}", false) {}
    }
}

/**
 * The bar's right end, only while volumes are not on the device: "Vol. 20–21 not on this device" and a "From X3DL" button.
 * The button opens the old Sources panel's actions: pick the source, open one that needs a visit, fill gaps, check again.
 */
@Composable
private fun SourceBar(
    note: String,
    from: String?,
    rows: List<SourceRow>,
    noSources: Boolean,
    fillGaps: Boolean,
    onFillGaps: (Boolean) -> Unit,
    onRefresh: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (note.isNotEmpty()) {
                Text(note, color = Glass.secondary, fontSize = Glass.body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            }
            Pill(
                if (from != null) stringResource(MR.strings.glass_title_from_button, from) else stringResource(MR.strings.glass_title_source_button),
                onClick = { open = true },
                icon = "download",
                trailingIcon = "chevDown",
                small = true,
            )
        }
        GlassMenu(open, { open = false }) {
            if (noSources) MenuItem(stringResource(MR.strings.glass_title_no_sources)) { open = false }
            rows.forEach { r ->
                MenuItem(r.label, selected = r.selected) {
                    open = false
                    r.onClick()
                }
            }
            DropdownMenuItem(
                text = { Text(stringResource(MR.strings.glass_title_fill_gaps), color = Glass.ink, fontSize = Glass.body) },
                trailingIcon = { GlassToggle(fillGaps, onFillGaps) },
                onClick = { onFillGaps(!fillGaps) },
            )
            MenuItem(stringResource(MR.strings.glass_title_refresh_sources)) {
                open = false
                onRefresh()
            }
        }
    }
}

/** The "volumes read on AniList" popover above its chip: number, -/+, slider; saves on release and on -/+ (debounced). */
@Composable
private fun VolumePopover(
    entry: AniListLibraryEntry,
    max: Int,
    save: GlassTitleScreenModel.VolumeSave,
    onVolume: (n: Int, debounce: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val blue = Color(0xFF02A9FF)
    var n by remember { mutableIntStateOf(entry.progressVolumes) }
    // a failed save drops the optimistic number: follow the entry back
    LaunchedEffect(entry.progressVolumes) { n = entry.progressVolumes }
    val above = remember {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ) = IntOffset(
                anchorBounds.left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
                (anchorBounds.top - popupContentSize.height - 8).coerceAtLeast(0),
            )
        }
    }
    Popup(popupPositionProvider = above, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        Column(
            Modifier.width(340.dp).background(Glass.raised).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(MR.strings.glass_title_volumes_read), color = Glass.secondary, fontSize = Glass.caption)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("$n", color = Glass.ink, fontSize = Glass.title, lineHeight = Glass.titleLine, fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(MR.strings.glass_title_volumes_of, entry.volumes?.takeIf { it > 0 }?.toString() ?: "?"),
                        color = Glass.secondary,
                        fontSize = Glass.body,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("−" to -1, "+" to 1).forEach { (sign, d) ->
                        Box(
                            Modifier.size(40.dp).clip(RectangleShape).border(1.dp, Glass.line, RectangleShape).clickable {
                                val next = (n + d).coerceIn(0, max)
                                if (next != n) {
                                    n = next
                                    onVolume(next, true)
                                }
                            },
                            contentAlignment = Alignment.Center,
                        ) { Text(sign, color = Glass.ink, fontSize = Glass.heading) }
                    }
                }
            }
            Slider(
                value = n.toFloat(),
                onValueChange = { n = it.roundToInt() },
                onValueChangeFinished = { if (n != entry.progressVolumes) onVolume(n, false) },
                valueRange = 0f..max.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = Glass.ink,
                    activeTrackColor = blue,
                    inactiveTrackColor = Glass.ink.copy(alpha = 0.18f),
                ),
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(0, max / 3, max * 2 / 3, max).forEach { Text("$it", color = Glass.secondary, fontSize = Glass.caption) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                when (save) {
                    GlassTitleScreenModel.VolumeSave.Idle ->
                        Text(stringResource(MR.strings.glass_title_volumes_hint), color = Glass.secondary, fontSize = Glass.caption)
                    is GlassTitleScreenModel.VolumeSave.Saving -> {
                        CircularProgressIndicator(Modifier.size(14.dp), color = Glass.ice, strokeWidth = 2.dp)
                        Text(stringResource(MR.strings.glass_title_volumes_saving, save.n), color = Glass.ice, fontSize = Glass.caption)
                    }
                    is GlassTitleScreenModel.VolumeSave.Saved ->
                        Text(stringResource(MR.strings.glass_title_volumes_saved, save.n), color = Glass.green, fontSize = Glass.caption)
                    is GlassTitleScreenModel.VolumeSave.Failed -> {
                        Text(stringResource(MR.strings.glass_title_volumes_failed, save.back), color = Glass.red, fontSize = Glass.caption)
                        Text(
                            stringResource(MR.strings.glass_title_volumes_retry),
                            color = Glass.red,
                            fontSize = Glass.caption,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable {
                                n = save.n
                                onVolume(save.n, false)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** One failed download: its reason and a Try again pill (tablet grid and phone column). */
@Composable
internal fun FailedRow(r: RealDebridQueue.Row, here: Set<Int>, active: Set<Int>, request: (List<Int>) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            // chimahon: only the row's volumes not on the tablet (a pack of 1-4 for 1-2 failed 1-2)
            GlassDownloads.shownReason(r.reason).let { why ->
                val vols = CoverageMatch.ranges(r.volumes.filter { it !in here })
                if (why.isEmpty()) {
                    stringResource(MR.strings.glass_title_failed_bare, vols)
                } else {
                    stringResource(MR.strings.glass_title_failed, vols, why)
                }
            },
            color = Glass.secondary,
            fontSize = Glass.body,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Pill(
            stringResource(MR.strings.glass_title_try_again),
            onClick = { request(r.volumes.filter { it !in here && it !in active }) },
            small = true,
        )
    }
}

@Composable
private fun VolumeCellView(
    cell: VolumeCell,
    nearby: String?,
    localCover: File?,
    hidden: Boolean,
    cover: String?,
    seriesCover: String?,
    colours: StatusColours,
    current: Boolean,
    onOpen: (LocalVolume) -> Unit,
    onFetch: () -> Unit,
    onCancel: () -> Unit,
    actions: VolumeActions,
    /** Select mode: null = off; else whether this cell is picked and whether it is the locked reading volume. */
    select: CellSelect? = null,
    onToggle: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val local = cell.local
    val failed = cell.state == VolState.FAILED
    val image = volumeImage(localCover, cover, seriesCover) // the series cover stands in (dimmed) when neither exists
    Box(modifier) {
        VolumeTile(
            state = cell.state,
            number = cell.number,
            image = image,
            fraction = cell.fraction,
            standIn = localCover == null && cover == null,
            blurred = hidden,
            onDevice = cell.state == VolState.READ && local != null,
            nearby = nearby,
            colours = colours,
            current = current || select?.picked == true,
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = {
                        when {
                            select != null -> onToggle()
                            local != null -> onOpen(local)
                            cell.state == VolState.NONE || cell.state == VolState.READ || failed -> onFetch() // READ here = read on AniList, not on the tablet
                            else -> menu = true
                        }
                    },
                    onLongClick = { if (local != null && select == null) menu = true },
                ),
            overlay = { CellOverlay(select, local?.bookmark == true) },
        )
        if (local != null) {
            VolumeMenu(menu, { menu = false }, cell.number, local, actions)
        } else {
            GlassMenu(menu, { menu = false }) {
                MenuItem(stringResource(MR.strings.action_cancel)) {
                    menu = false
                    onCancel()
                }
            }
        }
    }
}

@Composable
private fun FetchDialog(
    lines: List<FetchLine>,
    sourceName: (Long) -> String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onByHand: () -> Unit,
    onTorrent: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RectangleShape,
        containerColor = Glass.panel,
        titleContentColor = Glass.ink,
        textContentColor = Glass.ink,
        title = {
            // what the jobs add: a pack's volumes already on the tablet are skipped by the import
            val adds = lines.flatMap { l -> if (l is FetchLine.Device) l.volumes else (l as FetchLine.FromPack).adds }.sorted()
            Text(stringResource(MR.strings.glass_title_fetch_confirm, CoverageMatch.ranges(adds)), fontSize = Glass.heading)
        },
        text = {
            Column(
                Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                lines.forEach { l ->
                    Text(
                        when (l) {
                            is FetchLine.Device -> stringResource(MR.strings.glass_title_from_device, CoverageMatch.ranges(l.volumes), l.name)
                            is FetchLine.FromPack -> when {
                                l.rest -> stringResource(
                                    MR.strings.glass_title_pack_rest,
                                    CoverageMatch.ranges(l.adds),
                                    CoverageMatch.ranges(l.pack.volumes),
                                    sourceName(l.pack.sourceId),
                                )
                                l.already.isNotEmpty() -> stringResource(
                                    MR.strings.glass_title_pack_here,
                                    CoverageMatch.ranges(l.pack.volumes),
                                    sourceName(l.pack.sourceId),
                                    CoverageMatch.ranges(l.adds),
                                    CoverageMatch.ranges(l.already),
                                )
                                else -> stringResource(
                                    if (l.pack.volumes.size > 1) MR.strings.glass_title_pack else MR.strings.glass_title_single,
                                    CoverageMatch.ranges(l.pack.volumes),
                                    sourceName(l.pack.sourceId),
                                )
                            }
                        },
                        fontSize = Glass.body,
                    )
                }
            }
        },
        confirmButton = { Pill(stringResource(MR.strings.glass_title_fetch), onClick = onConfirm, primary = true, small = true) },
        dismissButton = {
            // two rows: three pills do not fit a phone's dialog
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(stringResource(MR.strings.glass_torrent_use), onClick = onTorrent, small = true)
                    Pill(stringResource(MR.strings.glass_manual_by_hand), onClick = onByHand, small = true)
                }
                Pill(stringResource(MR.strings.action_cancel), onClick = onDismiss, small = true)
            }
        },
    )
}

@Composable
internal fun GlassMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RectangleShape,
        containerColor = Glass.raised,
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
    ) { content() }
}

@Composable
internal fun MenuItem(text: String, selected: Boolean = false, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Text(
                text,
                color = if (selected) Glass.ice else Glass.ink,
                fontSize = Glass.body,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
        },
        onClick = onClick,
    )
}
