package kumahon.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorFilter
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.compose.foundation.Image
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.drawscope.Stroke
import chimahon.lang.WordOutline
import chimahon.ocr.OcrTextBlock
import chimahon.ocr.lensLookupText
import chimahon.ocr.orderedLineIndices
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import chimahon.ocr.LensHttp
import java.io.File

const val PLACE_DEBOUNCE_MS = 2_000L

object Look {
    val page = Color(0xFF080808)
    val panel = Color(0xFF151515)
    val bar = Color(0xFF151515).copy(alpha = 0.95f)
    val soft = Color(0xFF2A2A2A)
    val raised = Color(0xFF1E1E1E)
    val softOnRaised = Color(0xFF3D3D3D)
    val text = Color.White
    val quiet = Color(0xFFA6A6A6)
    val track = Color.White.copy(alpha = 0.17f)
    val accent = Color(0xFF9CC9FF)
    val inter = FontFamily(
        Font("fonts/Inter.ttf", FontWeight.Normal),
        Font("fonts/Inter.ttf", FontWeight.Bold, variationSettings = FontVariation.Settings(FontWeight.Bold, FontStyle.Normal)),
    )
    val base = TextStyle(fontFamily = inter, color = text, fontSize = 14.sp, fontFeatureSettings = "tnum")
}

@Composable
fun ReaderScreen(series: String, volume: File, cache: File, onBack: () -> Unit, onFullscreen: () -> Unit, places: PlaceStore? = null, placed: () -> Unit = {}, kit: OcrKit? = null, pace: PcPace? = null, readerPrefs: ReaderPrefs? = null, readingLog: ReadingLog? = null, onDictionaries: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val opened by androidx.compose.runtime.key(volume) { produceState<Result<Pages?>?>(null, volume) {
        val r = withContext(NonCancellable + Dispatchers.IO) { runCatching { openVolume(volume, cache) } }
        value = r
        try { awaitCancellation() } finally { r.getOrNull()?.close() }
    } }
    val r = opened
    val pages = r?.getOrNull()
    if (pages != null && pages.count > 0) {
        val label = volumeLabel(volume)
        val start = remember(pages) { places?.resume(series, label, pages.count) ?: 0 }
        val saved = remember(pages) { intArrayOf(start) }
        var current by remember(pages) { mutableStateOf(start) }
        fun save(p: Int) {
            if (places == null || p == saved[0]) return
            saved[0] = p
            if (places.record(series, label, p, pages.count, pages.damaged)) placed()
        }
        LaunchedEffect(current) { delay(PLACE_DEBOUNCE_MS); save(current) }
        DisposableEffect(pages) {
            places?.flush = { save(current) }
            onDispose { save(current); places?.flush = {} }
        }
        val ocr = remember(pages) { kit?.let { k -> PageOcr(FileOcrStorage(ocrFileOf(volume)!!), pages::bytes, { lensBlocks(k.http, it) }, scope, reread = readerPrefs?.let { { b, blocks -> hayaiOnThisPc(b, blocks) } }, rereadOn = { readerPrefs?.hayai == true }) } }
        val host = remember(pages) { kit?.let { k -> LookupHost(k.dict, k.cards, scope, series, label, { runCatching { k.dict.entries().any { !it.missing && it.enabled } }.getOrDefault(true) }, onDictionaries, pages::bytes, k.pictures) } }
        val link = remember(pages) { pace?.link(series, label) }
        val sharpen = remember(readerPrefs) { readerPrefs?.let { p -> PcSharpen(p.sharperDir, model = { p.sharperModel }) } }
        val recorder = remember(pages) { readingLog?.open(series, label) }
        val chars: (Int) -> Int = { i -> ocr?.blocks?.get(i)?.sumOf { b -> b.lines.sumOf { it.length } } ?: 0 }
        DisposableEffect(recorder) { onDispose { recorder?.close(chars) } }
        androidx.compose.runtime.key(pages) { ReaderView(pages, series, label, onBack, onFullscreen, start, ocr, host, kit?.hd, kit?.cards?.takeIf { kit.outline?.on == true }, link, kit?.cards, readerPrefs, sharpen = sharpen, onView = { recorder?.view(it, chars) }) { current = it } }
    } else {
        ProvideTextStyle(Look.base) {
            Column(Modifier.fillMaxSize().background(Look.page).padding(32.dp).clickable(onClick = onBack)) {
                Text(if (r == null) "Opening..." else "Cannot read pages from ${volume.name}.", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                if (r != null) Text("Back", color = Look.quiet, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

private fun decode(bytes: ByteArray): ImageBitmap? =
    runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ReaderView(pages: Pages, title: String, volume: String, onBack: () -> Unit, onFullscreen: () -> Unit, initialPage: Int = 0, ocr: PageOcr? = null, lookup: LookupHost? = null, hd: HdMode? = null, cards: KumapieCards? = null, pace: PaceLink? = null, colours: KumapieCards? = null, prefs: ReaderPrefs? = null, initialView: Int = 1, sharpen: PcSharpen? = null, onView: (List<Int>) -> Unit = {}, onPage: (Int) -> Unit = {}) {
    var page by remember { mutableStateOf(initialPage) }
    val limit = readingLimit(pace, pages)
    var view by remember { mutableStateOf(initialView) }
    if (limit <= 0 || page >= limit) {
        Column {
            Text(if (limit < 0) "Checking pages…" else "Paused here")
            if (limit > 0) Btn("Back to page $limit") { page = limit - 1 }
            if (pace != null) PauseUndo(pace.pace, pace.mediaId)
            Btn("Back", onClick = onBack)
        }
        return
    }
    LaunchedEffect(page) { onPage(page) }
    val count = minOf(limit, pages.count)
    val list = rememberLazyListState(page)
    val scope = rememberCoroutineScope()
    val sizes = remember { mutableStateMapOf<Int, Size>() }
    var boxSize by remember { mutableStateOf(Size.Zero) }
    val fit = prefs?.fitWidth == true
    val sharp = sharpen?.takeIf { prefs?.sharper == true }
    val ready = sharp?.ready ?: -1
    val pageBytes: (Int) -> ByteArray = { i -> pages.bytes(i).let { raw -> sharp?.copy(raw) ?: raw } }
    LaunchedEffect(page, view, sharp) {
        if (sharp == null) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            for (i in page until minOf(count, page + 4)) {
                if (!isActive) break
                runCatching { sharp.make(pages.bytes(i)) }
            }
        }
    }
    LaunchedEffect(view, list, count) {
        if (view != SCROLL) return@LaunchedEffect
        list.scrollToItem(page.coerceIn(0, count - 1))
        snapshotFlow { list.layoutInfo.visibleItemsInfo.map { Triple(it.index, it.offset, it.size) } to list.layoutInfo.viewportEndOffset }
            .collect { (items, end) ->
                if (list.isScrollInProgress) pageAt(items, end / 3)?.let { if (it != page) page = it }
            }
    }
    LaunchedEffect(list.isScrollInProgress) { if (list.isScrollInProgress) { lookup?.close(); hd?.hide() } }
    fun goTo(p: Int) {
        page = p
        if (view == SCROLL) scope.launch { list.scrollToItem(p) }
    }
    val paceUi = remember { PaceUi() }
    val paused = pace.paused(page + 1)
    val viewIds = if (view == SCROLL) listOf(page) else listOfNotNull(page, (page + 1).takeIf { view == 2 && page > 0 && it < count })
    LaunchedEffect(viewIds, paused) { onView(if (paused) emptyList() else viewIds) }
    LaunchedEffect(pace) { pace?.let { it.pace.open(it.mediaId) } }
    DisposableEffect(hd) { onDispose { hd?.hide() } }
    LaunchedEffect(page, view) {
        lookup?.close()
        hd?.hide()
        ocr?.fill((page until minOf(count, page + view + 2)).toList())
    }
    val decoded by produceState<List<Pair<Int, ImageBitmap?>>>(emptyList(), page, view, ready, count) {
        val ids = if (view == SCROLL) emptyList() else listOfNotNull(page, (page + 1).takeIf { view == 2 && page > 0 && it < count })
        value = withContext(Dispatchers.IO) { ids.map { it to runCatching { decode(pageBytes(it)) }.getOrNull() } }
    }
    fun apply(k: ReaderKey?) {
        when (k) {
            null -> {}
            ReaderKey.Forward, ReaderKey.Back, ReaderKey.First, ReaderKey.Last -> if (!paused) {
                if (view != SCROLL) page = move(k, page, count, view)
                else scope.launch {
                    when (k) {
                        ReaderKey.Forward -> list.animateScrollBy(boxSize.height * 0.9f)
                        ReaderKey.Back -> list.animateScrollBy(-boxSize.height * 0.9f)
                        ReaderKey.First -> goTo(0)
                        else -> goTo(count - 1)
                    }
                }
            }
            ReaderKey.Exit -> onBack()
            ReaderKey.Fullscreen -> onFullscreen()
        }
    }
    val focus = remember { FocusRequester() }
    val wheel = remember { WheelGate() }
    LaunchedEffect(paceUi.typing) { if (!paceUi.typing) focus.requestFocus() }
    val shown = decoded.filter { it.first < count }
    val shownRtl = shown.reversed()
    val rects = pageRects(boxSize, shownRtl.map { (_, b) -> b?.let { Size(it.width.toFloat(), it.height.toFloat()) } })
    val placed: List<Pair<Int, Rect?>> = if (view == SCROLL) {
        list.layoutInfo.visibleItemsInfo.map { item ->
            item.index to sizes[item.index]?.let { s ->
                val ps = scrollPageSize(boxSize, s, fit)
                Rect((boxSize.width - ps.width) / 2f, item.offset.toFloat(), (boxSize.width + ps.width) / 2f, item.offset + ps.height)
            }
        }
    } else shownRtl.mapIndexed { i, (id, _) -> id to rects[i] }
    val placedNow by rememberUpdatedState(placed)
    fun hitAt(at: Offset): OcrHit? {
        if (ocr == null) return null
        placedNow.forEach { (id, rect) -> rect?.takeIf { at.x in it.left..it.right && at.y in it.top..it.bottom }?.let { r -> hitOcr(ocr.blocks[id].orEmpty(), r, at, id)?.let { return it } } }
        return null
    }
    val outlines = remember { mutableStateMapOf<Int, Pair<List<OcrTextBlock>, List<String?>>>() }
    var bubble by remember { mutableStateOf<String?>(null) }
    var panel by remember { mutableStateOf(false) }
    val shownPages = if (view == SCROLL) listOf(page + 1) else shown.map { it.first + 1 }
    val marks = prefs?.bookmarks(title, volume).orEmpty()
    fun bookmark() { if (prefs != null && shownPages.isNotEmpty()) prefs.toggle(title, volume, shownPages) }
    val filter = prefs?.let { lightFilter(it.brightness, it.grey, it.invert) }
    val outlineKeys = placed.map { (id, _) -> ocr?.blocks?.get(id) }
    LaunchedEffect(outlineKeys, lookup?.open == null, cards) {
        if (cards == null || ocr == null) return@LaunchedEffect
        for ((id, _) in placed) {
            val blocks = ocr.blocks[id] ?: continue
            withContext(Dispatchers.IO) { runCatching { cards.outlines(blocks.map { it.lines.joinToString("") }) }.getOrNull() }?.let { outlines[id] = blocks to it }
        }
    }
    val density = LocalDensity.current.density
    fun show(h: OcrHit) {
        if (hd?.on != true || !hd.show(h, h.span(1).let { (it.left / density).toInt() to (it.top / density).toInt() }, pages::bytes)) lookup?.show(h)
    }
    var lensWord by remember { mutableStateOf<Pair<String, OcrHit>?>(null) }
    var lensPending by remember { mutableStateOf<String?>(null) }
    fun look(h: OcrHit) {
        lensWord?.takeIf { it.first == h.key }?.let { return show(it.second) }
        if (h.block.lensLookupText(h.offset, h.block.orderedLineIndices()) == null) return show(h)
        if (lensPending == h.key) return
        lensPending = h.key
        scope.launch {
            val better = withContext(Dispatchers.IO) { h.withLensWord { text -> if (hd?.on == true) hd.matchLength(text) else lookup?.matchLength(text) } }
            lensWord = h.key to better
            if (lensPending == h.key) {
                lensPending = null
                show(better)
            }
        }
    }
    ProvideTextStyle(Look.base) {
        Column(
            Modifier.fillMaxSize().background(Look.page).focusRequester(focus).focusable().onPreviewKeyEvent { e ->
                if (hd?.over == true && hd.showing && e.key != Key.Escape) return@onPreviewKeyEvent true
                if (paceUi.typing) {
                    if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) paceUi.close()
                    return@onPreviewKeyEvent e.key == Key.Escape
                }
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && panel) {
                    panel = false
                    return@onPreviewKeyEvent true
                }
                if (e.type == KeyEventType.KeyDown && e.key == Key.B && prefs != null) {
                    bookmark()
                    return@onPreviewKeyEvent true
                }
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && bubble != null) {
                    bubble = null
                    return@onPreviewKeyEvent true
                }
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && hd?.showing == true) {
                    hd.hide()
                    return@onPreviewKeyEvent true
                }
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && lookup?.open != null) {
                    lookup.escape()
                    return@onPreviewKeyEvent true
                }
                val k = if (e.type == KeyEventType.KeyDown) readerKey(e.key) else null
                apply(k)
                k != null
            },
        ) {
            TopBar(title, volume, pages.damaged, view, onBack, prefs?.let { shownPages.any { it in marks } }, ::bookmark, prefs?.let { { panel = !panel } }) {
                view = it
                goTo(spreadStart(page, it))
            }
            Box(
                Modifier.weight(1f).fillMaxWidth().onSizeChanged { boxSize = Size(it.width.toFloat(), it.height.toFloat()) }
                    .onPointerEvent(PointerEventType.Move) { e ->
                        val p = e.changes.first().position
                        if (lookup != null && e.keyboardModifiers.isShiftPressed && hd?.over != true && lookup.bounds?.contains(p) != true) hitAt(p)?.let(::look)
                    }
                    .onPointerEvent(PointerEventType.Press) { e ->
                        if (e.buttons.isSecondaryPressed) bubble = hitAt(e.changes.first().position)?.block?.lines?.joinToString("")
                    }
                    .onPointerEvent(PointerEventType.Scroll) { e ->
                        val c = e.changes.first()
                        if (view != SCROLL && !c.isConsumed && lookup?.bounds?.contains(c.position) != true) apply(wheel.feed(c.scrollDelta.y, System.currentTimeMillis()))
                    }
                    .pointerInput(shown, boxSize, lookup, view) {
                        detectTapGestures { p ->
                            val h = if (lookup != null) hitAt(p) else null
                            when {
                                bubble != null -> bubble = null
                                h != null -> look(h)
                                hd?.showing == true -> hd.hide()
                                lookup?.open != null -> lookup.close()
                                else -> apply(tapKey(p.x, size.width.toFloat()))
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                val bitmaps = shownRtl.map { it.second }
                if (view == SCROLL && boxSize.height > 0f) {
                    LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(count) { i -> ScrollPage(pageBytes, ready, i, boxSize, fit, filter, sizes) }
                    }
                } else if (bitmaps.size == 1) {
                    val b = bitmaps[0]
                    if (b != null) Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, colorFilter = filter) else Text("Cannot show this page.", color = Look.quiet)
                } else if (bitmaps.size == 2) {
                    Row(Modifier.fillMaxSize()) {
                        bitmaps.forEachIndexed { i, b ->
                            if (b != null) Image(b, null, Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Fit, alignment = if (i == 0) Alignment.CenterEnd else Alignment.CenterStart, colorFilter = filter)
                            else Box(Modifier.weight(1f))
                        }
                    }
                }
                if (cards != null) Canvas(Modifier.fillMaxSize()) {
                    placed.forEach { (id, r) ->
                        if (r == null) return@forEach
                        val (blocks, states) = outlines[id] ?: return@forEach
                        blocks.forEachIndexed { j, b ->
                            val s = states.getOrNull(j) ?: return@forEachIndexed
                            val w = (b.xmax - b.xmin) * r.width
                            val h = (b.ymax - b.ymin) * r.height
                            if (!WordOutline.skipped(b.lines.joinToString(""), minOf(w, h) / minOf(r.width, r.height)))
                                drawRect(Color(WordOutline.COLOURS.getValue(s)), Offset(r.left + b.xmin * r.width, r.top + b.ymin * r.height), Size(w, h), style = Stroke(3.dp.toPx()))
                        }
                    }
                }
                hd?.match?.takeIf { hd.showing }?.let { (h, n) ->
                    Canvas(Modifier.fillMaxSize()) {
                        val r = h.span(n)
                        val w = 3.dp.toPx()
                        if (h.vertical) drawLine(Look.accent, Offset(r.right + w, r.top), Offset(r.right + w, r.bottom), w)
                        else drawLine(Look.accent, Offset(r.left, r.bottom + w), Offset(r.right, r.bottom + w), w)
                    }
                }
                if (lookup != null) LookupLayer(lookup, Modifier.align(Alignment.TopStart))
                bubble?.let { BubblePanel(it, colours, Modifier.align(Alignment.BottomCenter).padding(24.dp)) }
                if (hd?.on == true) HdLayer(hd, boxSize, density, Modifier.align(Alignment.TopStart))
                if (panel && prefs != null) ReaderPanel(prefs, Modifier.align(Alignment.TopEnd), sharpen?.failing == true, ocr?.rereadFailing?.value == true, ocr?.readingAgain?.value == true, ocr?.let { o -> { scope.launch { o.readAgain(shownPages.map { it - 1 }) } } })
                if (pace != null) {
                    PaceBlock(pace, paceUi, page + 1, { goTo(spreadStart(it.coerceIn(0, count - 1), view)) }, onBack)
                    PaceSheets(pace, paceUi, title)
                }
            }
            BottomBar(page, count, prefs?.let { marks }, { goTo(spreadStart(it - 1, view)) }, lookup != null, ocr?.failed?.value?.let { "OCR failed, retrying on page turn" }, pace?.let { { PaceBar(it, paceUi, pages, (if (view == 2 && page > 0) minOf(page + 1, count - 1) else page) + 1) } })
        }
    }
}

@Composable
private fun ScrollPage(bytes: (Int) -> ByteArray, ready: Int, i: Int, box: Size, fit: Boolean, filter: ColorFilter?, sizes: MutableMap<Int, Size>) {
    val b by produceState<Result<ImageBitmap?>?>(null, i, ready) {
        value = withContext(Dispatchers.IO) { runCatching { decode(bytes(i)) } }
        value?.getOrNull()?.let { sizes[i] = Size(it.width.toFloat(), it.height.toFloat()) }
    }
    val s = scrollPageSize(box, sizes[i], fit)
    val d = LocalDensity.current
    Box(Modifier.fillMaxWidth().height(with(d) { s.height.toDp() }), contentAlignment = Alignment.Center) {
        val img = b?.getOrNull()
        if (img != null) Image(img, null, Modifier.width(with(d) { s.width.toDp() }).fillMaxHeight(), contentScale = ContentScale.FillBounds, colorFilter = filter)
        else if (b != null) Text("Cannot show this page.", color = Look.quiet)
    }
}

@Composable
fun Ic(name: String, tint: Color = Look.quiet, size: Int = 20) = Icon(Phosphor[name], null, Modifier.size(size.dp), tint = tint)

@Composable
private fun IconBtn(name: String, enabled: Boolean = true, onClick: () -> Unit = {}) =
    Box(Modifier.size(48.dp).alpha(if (enabled) 1f else 0.4f).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) { Ic(name, size = 24) }

@Composable
private fun TopBar(title: String, volume: String, damaged: String?, view: Int, onBack: () -> Unit, bookmarked: Boolean?, onBookmark: () -> Unit, onGear: (() -> Unit)?, setView: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().height(56.dp).background(Look.bar).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBtn("chevLeft", onClick = onBack)
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp, end = 10.dp).widthIn(max = 420.dp))
        Text(volume, color = Look.quiet, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 360.dp))
        damaged?.let { Text(it, color = Look.accent, maxLines = 1, modifier = Modifier.padding(start = 14.dp)) }
        Box(Modifier.weight(1f))
        ViewChip("page1", "1", view == 1) { setView(1) }
        ViewChip("page2", "2", view == 2) { setView(2) }
        ViewChip("list", "Scroll", view == SCROLL) { setView(SCROLL) }
        IconBtn("gear", enabled = onGear != null) { onGear?.invoke() }
        Row(Modifier.padding(horizontal = 6.dp).height(40.dp).alpha(0.4f).background(Look.soft).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Ic("crop", Look.text)
            Text("OCR", fontWeight = FontWeight.Bold)
        }
        IconBtn(if (bookmarked == true) "bookmarkFill" else "bookmark", enabled = bookmarked != null, onClick = onBookmark)
    }
}

@Composable
private fun ViewChip(icon: String, label: String, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val c = if (on) Look.text else Look.quiet
    Row(
        Modifier.height(48.dp).alpha(if (enabled) 1f else 0.4f).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Ic(icon, c)
        Text(label, color = c, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, fontSize = if (on) 16.sp else 14.sp, maxLines = 1)
    }
}

@Composable
private fun Kbd(content: @Composable () -> Unit) =
    Box(Modifier.widthIn(min = 26.dp).height(24.dp).background(Look.soft).padding(horizontal = 7.dp), contentAlignment = Alignment.Center) { content() }

@Composable
private fun Hint(keys: @Composable () -> Unit, label: String, enabled: Boolean = true) =
    Row(Modifier.padding(start = 14.dp).alpha(if (enabled) 1f else 0.4f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        keys()
        Text(label, color = Look.quiet, fontSize = 13.sp, maxLines = 1)
    }

@Composable
private fun KbdText(t: String) = Kbd { Text(t, fontSize = 12.sp, fontWeight = FontWeight.Bold) }

@Composable
private fun BottomBar(page: Int, count: Int, marks: Set<Int>?, onMark: (Int) -> Unit, look: Boolean, ocrNote: String?, paceBar: (@Composable () -> Unit)?) {
    Box(Modifier.fillMaxWidth().background(Look.bar)) {
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().height(3.dp).background(Look.track)) {
                Box(Modifier.fillMaxWidth(((page + 1f) / count).coerceIn(0f, 1f)).fillMaxHeight().background(Look.accent))
            }
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                paceBar?.invoke()
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text("${page + 1} / $count", fontWeight = FontWeight.Bold) }
                Hint({ Kbd { Ic("chevLeft", Look.text, 14) }; Spacer(Modifier.width(2.dp)); Kbd { Ic("chevRight", Look.text, 14) } }, "Page")
                Hint({ KbdText("Shift") }, "Look up", enabled = look)
                Hint({ KbdText("O") }, ocrNote ?: "OCR", enabled = ocrNote != null)
                Hint({ KbdText("B") }, "Bookmark", enabled = marks != null)
            }
        }
        if (!marks.isNullOrEmpty()) BookmarkMarks(marks, count, onMark, Modifier.padding(top = 3.dp))
    }
}

class OcrKit(val http: LensHttp, val dict: DictionaryStore, val cards: KumapieCards, val hd: HdMode? = null, val active: ActiveSync? = null, val outline: FileFlag? = null, val pictures: File? = null)

class SyncChoice(private val file: File) {
    var value by mutableStateOf(runCatching { file.readText().trim() }.getOrNull()?.ifEmpty { null })
        private set
    val syncs: Boolean get() = value == KUMAPIE

    fun set(v: String) {
        runCatching { file.writeText(v) }.onFailure { System.err.println("sync choice: $it") }
        value = v
    }

    companion object {
        const val KUMAPIE = "kumapie"
        const val NONE = "none"
    }
}

class FileFlag(private val file: File) {
    var on by mutableStateOf(file.exists())
        private set

    fun set(v: Boolean) {
        runCatching { if (v) file.createNewFile() else file.delete() }
        on = file.exists()
    }
}
