package eu.kanade.presentation.reader.glass

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.BiasAlignment
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassChip
import eu.kanade.presentation.glass.GlassIcon
import eu.kanade.presentation.glass.Pill
import eu.kanade.tachiyomi.ui.reader.eyes.EyeHeat
import eu.kanade.tachiyomi.ui.reader.eyes.EyePoint
import eu.kanade.tachiyomi.ui.reader.eyes.EyeTracker
import eu.kanade.tachiyomi.ui.reader.eyes.GazeFit
import eu.kanade.tachiyomi.ui.reader.eyes.GazeModel
import eu.kanade.tachiyomi.ui.reader.eyes.GazeSample
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.max

private val DotX = floatArrayOf(0.07f, 0.5f, 0.93f)
private val DotY = floatArrayOf(0.1f, 0.5f, 0.82f)

@Composable
fun GlassEyeLive(tracker: EyeTracker, dot: Boolean, outline: Boolean, boxAt: (Float, Float) -> RectF?) {
    if (!dot && !outline) return
    val p by tracker.point.collectAsState()
    var origin by remember { mutableStateOf(Offset.Zero) }
    var candidate by remember { mutableStateOf<RectF?>(null) }
    var since by remember { mutableLongStateOf(0L) }
    var shown by remember { mutableStateOf<RectF?>(null) }
    LaunchedEffect(p, outline) {
        val q = p
        val r = if (outline && q != null) boxAt(q.first, q.second) else null
        val now = SystemClock.uptimeMillis()
        if (r != candidate) {
            candidate = r
            since = now
        }
        if (now - since >= 300 || r == null && q == null) shown = r
    }
    Canvas(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionOnScreen() }) {
        shown?.let { r ->
            drawRect(Glass.ice, Offset(r.left - origin.x, r.top - origin.y), Size(r.width(), r.height()), style = Stroke(3.dp.toPx()))
        }
        val q = p
        if (dot && q != null) {
            drawCircle(Glass.ice.copy(alpha = 0.3f), 14.dp.toPx(), Offset(q.first - origin.x, q.second - origin.y))
        }
    }
}

@Composable
fun GlassEyeCalibration(tracker: EyeTracker, onDone: (GazeModel?) -> Unit) {
    val metrics = LocalContext.current.resources.displayMetrics
    var origin by remember { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    var attempt by remember { mutableIntStateOf(0) }
    var current by remember { mutableIntStateOf(0) }
    var outcome by remember { mutableStateOf<Pair<GazeModel?, Double?>?>(null) }
    var live by remember { mutableStateOf<Offset?>(null) }
    val progress = remember { Animatable(0f) }
    val seen by tracker.faceSeen.collectAsState()

    BackHandler { onDone(null) }
    DisposableEffect(Unit) { onDispose { tracker.collector = null } }
    LaunchedEffect(attempt, box) {
        if (box == IntSize.Zero) return@LaunchedEffect
        outcome = null
        val samples = CopyOnWriteArrayList<GazeSample>()
        for (i in 0 until 9) {
            current = i
            val tx = (origin.x + box.width * DotX[i % 3]).toDouble()
            val ty = (origin.y + box.height * DotY[i / 3]).toDouble()
            val start = SystemClock.uptimeMillis()
            tracker.collector = { f -> if (SystemClock.uptimeMillis() - start >= 300) samples += GazeSample(f, tx, ty, i) }
            progress.snapTo(0f)
            progress.animateTo(1f, tween(2000, easing = LinearEasing))
        }
        tracker.collector = null
        current = 9
        val all = samples.toList()
        val model = if (all.size >= 40) GazeFit.fit(all) else null
        val error = model?.let { GazeFit.looError(all) }
        outcome = model to error
        Log.i("EyeTracker", "calib samples=${all.size} loo=${error?.toInt()}px box=${box.width}x${box.height}")
        if (model != null && error != null) {
            val seen = CopyOnWriteArrayList<Pair<Double, Double>>()
            tracker.collector = { f ->
                val p = model.predict(f)
                seen += p
                live = Offset(p.first.toFloat(), p.second.toFloat())
            }
            delay(6000)
            tracker.collector = null
            live = null
            if (seen.isNotEmpty()) {
                Log.i("EyeTracker", "follow x ${seen.minOf { it.first }.toInt()}..${seen.maxOf { it.first }.toInt()} y ${seen.minOf { it.second }.toInt()}..${seen.maxOf { it.second }.toInt()} n=${seen.size}")
            }
            onDone(model)
        }
    }

    CompositionLocalProvider(LocalContentColor provides Glass.ink) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Glass.page.copy(alpha = 0.86f))
                .pointerInput(Unit) {}
                .onSizeChanged { box = it }
                .onGloballyPositioned { origin = it.positionOnScreen() },
        ) {
            for (i in 0 until 9) {
                val state = if (i < current) 1f else if (i == current) progress.value else 0f
                val here = i == current
                Canvas(
                    Modifier
                        .offset { IntOffset((box.width * DotX[i % 3]).toInt() - 20.dp.roundToPx(), (box.height * DotY[i / 3]).toInt() - 20.dp.roundToPx()) }
                        .size(40.dp),
                ) {
                    drawCircle(if (i < current) Glass.ink else Glass.toggleOff)
                    if (here) drawArc(Glass.ice, -90f, 360f * state, true)
                }
            }
            live?.let { p ->
                Canvas(
                    Modifier
                        .offset {
                            IntOffset(
                                (p.x - origin.x).toInt().coerceIn(0, box.width) - 14.dp.roundToPx(),
                                (p.y - origin.y).toInt().coerceIn(0, box.height) - 14.dp.roundToPx(),
                            )
                        }
                        .size(28.dp),
                ) {
                    drawCircle(Glass.ice)
                }
            }
            val done = outcome
            Column(
                Modifier.align(BiasAlignment(0f, -0.4f)).padding(horizontal = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(14.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.background(Glass.soft).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassIcon("eye", size = 20.dp, tint = Glass.secondary)
                        Box(Modifier.size(8.dp).background(if (seen) Glass.ice else Glass.secondary))
                        Text(stringResource(if (seen) MR.strings.glass_eyes_face_seen else MR.strings.glass_eyes_face_missing), fontSize = Glass.caption)
                    }
                    Column(Modifier.widthIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        when {
                            done == null -> {
                                Text(stringResource(MR.strings.glass_eyes_look), fontSize = Glass.heading, fontWeight = FontWeight.Bold)
                                Text(stringResource(MR.strings.glass_eyes_dot_of, (current + 1).coerceAtMost(9), 9), color = Glass.secondary, fontSize = Glass.body)
                            }
                            done.first != null && done.second != null -> {
                                val cm = done.second!! / ((metrics.xdpi + metrics.ydpi) / 2) * 2.54
                                Text(stringResource(MR.strings.glass_eyes_ready, String.format(Locale.US, "%.1f", cm)), fontSize = Glass.heading, fontWeight = FontWeight.Bold)
                                Text(stringResource(MR.strings.glass_eyes_follow), color = Glass.secondary, fontSize = Glass.body)
                            }
                            else -> Text(stringResource(MR.strings.glass_eyes_failed), fontSize = Glass.heading, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                if (done != null && (done.first == null || done.second == null)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(stringResource(MR.strings.glass_eyes_retry), { attempt++ }, primary = true, small = true)
                        Pill(stringResource(MR.strings.glass_eyes_skip), { onDone(null) }, small = true)
                    }
                }
            }
            if (outcome == null) {
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp).windowInsetsPadding(WindowInsets.systemBars)) {
                    Pill(stringResource(MR.strings.glass_eyes_skip), { onDone(null) }, small = true)
                }
            }
        }
    }
}

private fun decode(page: ReaderPage, side: Int): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    page.stream?.invoke()?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > side * 2) sample *= 2
    page.stream?.invoke()?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
}.getOrNull()

@Composable
private fun HeatPage(page: ReaderPage, points: List<EyePoint>, side: Int, modifier: Modifier = Modifier) {
    val picture by produceState<Bitmap?>(null, page, side) { value = withContext(Dispatchers.IO) { decode(page, side) } }
    val aspect = picture?.let { it.width / it.height.toFloat() } ?: 0.7f
    val heat = remember(points, aspect) {
        val w = 40
        val h = (w / aspect).toInt().coerceAtLeast(8)
        val grid = EyeHeat.grid(points, w, h)
        Bitmap.createBitmap(
            IntArray(w * h) { i -> EyeHeat.color(grid[i]) },
            w, h, Bitmap.Config.ARGB_8888,
        ).asImageBitmap()
    }
    Box(modifier.aspectRatio(aspect).background(Glass.soft)) {
        picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        Canvas(Modifier.fillMaxSize()) {
            drawImage(heat, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.High)
        }
    }
}

@Composable
fun GlassEyeHeatmapScreen(
    pages: List<ReaderPage>,
    points: List<EyePoint>,
    title: String,
    chapterLabel: String,
    startPage: Int?,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    var data by remember { mutableStateOf(points) }
    var open by remember { mutableStateOf(startPage) }
    var slowest by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    val direct = remember { startPage != null }
    val byPage = remember(data) { data.groupBy { it.page } }
    val seconds = remember(byPage) { byPage.mapValues { EyeHeat.seconds(it.value) } }
    val order = remember(pages, seconds, slowest) { if (slowest) pages.sortedByDescending { seconds[it.index] ?: 0f } else pages }

    BackHandler { if (open != null && !direct) open = null else onClose() }
    CompositionLocalProvider(LocalContentColor provides Glass.ink) {
        Box(Modifier.fillMaxSize().background(Glass.page).pointerInput(Unit) {}.windowInsetsPadding(WindowInsets.systemBars)) {
            val shown = open
            if (shown != null) {
                val pager = rememberPagerState(initialPage = shown.coerceIn(0, (pages.size - 1).coerceAtLeast(0))) { pages.size }
                HorizontalPager(pager, Modifier.fillMaxSize()) { i ->
                    Box(Modifier.fillMaxSize().padding(top = 64.dp, bottom = 16.dp), contentAlignment = Alignment.Center) {
                        HeatPage(pages[i], byPage[pages[i].index].orEmpty(), 1600)
                    }
                }
                Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).clickable { if (direct) onClose() else open = null }, contentAlignment = Alignment.Center) { GlassIcon("chevLeft", tint = Glass.secondary) }
                    val p = pages.getOrNull(pager.currentPage)
                    if (p != null) {
                        Text(
                            stringResource(MR.strings.glass_eyes_page_n, p.index + 1) + " · " + stringResource(MR.strings.glass_eyes_seconds, (seconds[p.index] ?: 0f).toInt()),
                            fontSize = Glass.label,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(48.dp).clickable(onClick = onClose), contentAlignment = Alignment.Center) { GlassIcon("chevLeft", tint = Glass.secondary) }
                        Column(Modifier.weight(1f).widthIn(min = 200.dp)) {
                            Text(stringResource(MR.strings.glass_eyes_where), fontSize = Glass.heading, fontWeight = FontWeight.Medium, maxLines = 1)
                            val minutes = (data.let { EyeHeat.seconds(it) } / 60f).let { if (it > 0f) max(1, it.toInt()) else 0 }
                            Text(
                                stringResource(MR.strings.glass_eyes_subtitle, title, chapterLabel, pages.size, minutes),
                                color = Glass.secondary,
                                fontSize = Glass.caption,
                                maxLines = 1,
                            )
                        }
                        GlassChip(stringResource(MR.strings.glass_eyes_in_order), selected = !slowest, onClick = { slowest = false })
                        GlassChip(stringResource(MR.strings.glass_eyes_slowest), selected = slowest, onClick = { slowest = true })
                        Pill(stringResource(MR.strings.glass_eyes_delete), { ask = true }, small = true, icon = "close", enabled = data.isNotEmpty())
                    }
                    if (data.isEmpty()) {
                        Text(
                            stringResource(MR.strings.glass_eyes_empty),
                            Modifier.fillMaxWidth().padding(32.dp),
                            color = Glass.secondary,
                            fontSize = Glass.body,
                            textAlign = TextAlign.Center,
                        )
                    }
                    LazyVerticalGrid(
                        GridCells.Adaptive(120.dp),
                        Modifier.weight(1f),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(24.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        items(order, key = { it.index }) { page ->
                            Column(Modifier.clickable { open = pages.indexOf(page) }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                HeatPage(page, byPage[page.index].orEmpty(), 320, Modifier.fillMaxWidth())
                                Text(stringResource(MR.strings.glass_eyes_page_n, page.index + 1), color = Glass.secondary, fontSize = Glass.caption)
                                Text(stringResource(MR.strings.glass_eyes_seconds, (seconds[page.index] ?: 0f).toInt()), fontSize = Glass.body, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Text(stringResource(MR.strings.glass_eyes_footer), Modifier.padding(horizontal = 24.dp, vertical = 12.dp), color = Glass.secondary, fontSize = Glass.caption)
                }
            }
        }
        if (ask) {
            AlertDialog(
                onDismissRequest = { ask = false },
                containerColor = Glass.raised,
                shape = RectangleShape,
                text = { Text(stringResource(MR.strings.glass_eyes_delete_ask), color = Glass.ink) },
                confirmButton = { Pill(stringResource(MR.strings.action_delete), { ask = false; onDelete(); data = emptyList() }, primary = true, small = true) },
                dismissButton = { Pill(stringResource(MR.strings.action_cancel), { ask = false }, small = true, onRaised = true) },
            )
        }
    }
}
