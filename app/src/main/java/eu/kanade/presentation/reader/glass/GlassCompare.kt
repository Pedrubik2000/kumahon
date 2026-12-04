package eu.kanade.presentation.reader.glass

import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import tachiyomi.presentation.core.util.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import tachiyomi.presentation.core.i18n.stringResource
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassChip
import eu.kanade.presentation.glass.GlassWideButton
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.viewer.PageUpscaler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.Buffer
import tachiyomi.i18n.MR
import java.util.Locale

/** The choices in the order shown. NomosUni only with a PC helper. */
internal fun compareChoices(pc: Boolean): List<String> = listOf("original", "best", "fast") + if (pc) listOf("nomos") else emptyList()

/** The order the versions are made in: the quickest first. */
internal fun compareMakeOrder(pc: Boolean): List<String> = listOf("fast", "best") + if (pc) listOf("nomos") else emptyList()

/** "4.1" for 4123 ms. */
internal fun compareSeconds(ms: Long): String = String.format(Locale.ROOT, "%.1f", ms / 1000.0)

/** The model the "Use ..." button sets; null on the Original (no button). */
internal fun compareUse(shown: String): String? = shown.takeIf { it != "original" }

private enum class Phase { Making, Ready, Failed, Silent }

/** [bytes]: the redraw as a JPEG, once made. [ms]: how long it took, 0 when it was already saved. */
private class Version(val phase: Phase, val ms: Long = 0, val bytes: ByteArray? = null)

@Composable
private fun rememberBitmap(bytes: ByteArray?): ImageBitmap? = produceState<ImageBitmap?>(null, bytes) {
    value = bytes?.let { withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
}.value

/**
 * "Compare on this page" (layout B: the page, and beside it, or under it on a phone, the versions to look at).
 * [pages]: the page on screen, or the two of a spread (the first is the one compared; "Other page" switches).
 * Each page counts in its own volume (a spread can join the last page of one volume and the first of the next).
 */
@Composable
fun GlassCompareScreen(
    pages: List<ReaderPage>,
    prefs: ReaderPreferences,
    onClose: () -> Unit,
    /** A version was chosen: the model is set; the reader shows the page again. Null: this view has no sharper pages (webtoon). */
    onUsed: (() -> Unit)?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pc by prefs.sharperPagesPc().collectAsState()
    val hasPc = pc.isNotBlank()
    val sharperOn by prefs.sharperPages().collectAsState()
    val savedModel by prefs.sharperPagesModel().collectAsState()
    val usedModel = PageUpscaler.modelName(savedModel)
    val maxSide by prefs.sharperPagesMaxSide().collectAsState()
    var clean by remember { mutableStateOf(prefs.sharperPagesDenoise().get()) }
    var which by remember { mutableIntStateOf(0) }
    val page = pages[which]
    var shown by remember { mutableStateOf("original") }
    var holding by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var original by remember(which) { mutableStateOf<ByteArray?>(null) }
    // one set of versions per page and Clean setting; leaving it ([gen] dies) stops what is not made yet
    val versions = remember(which, clean) { mutableStateMapOf<String, Version>() }
    val gen = remember(which, clean) { object { @Volatile var alive = true } }
    DisposableEffect(gen) { onDispose { gen.alive = false; PageUpscaler.cancelCompare() } }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = SystemClock.elapsedRealtime() } }
    // the PC helper works only a quarter of the time while someone uses the PC: say so (its /health knows)
    var pcBusy by remember { mutableStateOf(false) }
    LaunchedEffect(pc) {
        while (hasPc) {
            pcBusy = withContext(Dispatchers.IO) { pcPlaying(pc, prefs.sharperPagesPcToken().get()) }
            delay(20_000)
        }
    }
    var unreadable by remember(which) { mutableStateOf(false) }
    LaunchedEffect(which) {
        original = withContext(Dispatchers.IO) { runCatching { page.stream?.invoke()?.use { it.readBytes() } }.getOrNull() }
        unreadable = original == null
    }

    fun start(model: String) {
        val bytes = original ?: return
        val began = SystemClock.elapsedRealtime()
        versions[model] = Version(Phase.Making, began)
        val ready = PageUpscaler.compare(context, Buffer().write(bytes), page.index, page.chapter.pages, model, clean) { out, ms, silent ->
            if (gen.alive) versions[model] = if (out != null) Version(Phase.Ready, ms, out.readByteArray()) else Version(if (silent) Phase.Silent else Phase.Failed)
        }
        if (ready != null && gen.alive) versions[model] = Version(Phase.Ready, 0, ready.readByteArray())
    }
    // ponytail: the first start of each version waits in the one queue of PageUpscaler, so "Making… 12 s" counts from the start of the wait
    LaunchedEffect(original, gen) {
        if (original != null) withContext(Dispatchers.IO) { compareMakeOrder(hasPc).forEach(::start) }
    }
    if (shown == "nomos" && !hasPc) shown = "original"

    val originalBitmap = rememberBitmap(original)
    val versionBitmap = rememberBitmap(versions[shown]?.bytes)
    val picture = if (holding || shown == "original") originalBitmap else versionBitmap ?: originalBitmap

    fun name(model: String) = when (model) {
        "best" -> MR.strings.glass_reader_sharper_model_best
        "fast" -> MR.strings.glass_reader_sharper_model_fast
        "original" -> MR.strings.glass_compare_original
        else -> null
    }

    @Composable
    fun label(model: String) = name(model)?.let { stringResource(it) } ?: "NomosUni"

    @Composable
    fun stateLine(v: Version, model: String): String = when (v.phase) {
        Phase.Making -> PageUpscaler.paused?.let { stringResource(MR.strings.glass_compare_paused, it) }
            ?: stringResource(MR.strings.glass_compare_making, (now - v.ms) / 1000)
        Phase.Ready -> if (v.ms > 0) stringResource(MR.strings.glass_compare_ready_took, compareSeconds(v.ms)) else stringResource(MR.strings.glass_compare_ready)
        Phase.Failed -> stringResource(MR.strings.glass_compare_failed)
        Phase.Silent -> stringResource(MR.strings.glass_compare_pc_silent)
    }

    BackHandler(onBack = onClose)
    CompositionLocalProvider(LocalContentColor provides Glass.ink) {
        val wide = LocalConfiguration.current.screenWidthDp >= 600
        val pageArea: @Composable (Modifier) -> Unit = { modifier ->
            var box by remember { mutableStateOf(IntSize.Zero) }
            Box(
                modifier
                    .background(Glass.page)
                    .onSizeChanged { box = it }
                    .pointerInput(Unit) {
                        // hold = the original while the finger is down (after a moment, so that a pinch or a drag does not flash it)
                        detectTapGestures(
                            onPress = {
                                val wait = scope.launch { delay(250); holding = true }
                                tryAwaitRelease()
                                wait.cancel()
                                holding = false
                            },
                            // ponytail: double-tap zooms to the middle of the page, not to the tapped spot
                            onDoubleTap = { if (zoom > 1f) { zoom = 1f; pan = Offset.Zero } else zoom = 2.5f },
                        )
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, panChange, zoomChange, _ ->
                            zoom = (zoom * zoomChange).coerceIn(1f, 6f)
                            val maxX = box.width * (zoom - 1f) / 2f
                            val maxY = box.height * (zoom - 1f) / 2f
                            val moved = pan + panChange
                            pan = Offset(moved.x.coerceIn(-maxX, maxX), moved.y.coerceIn(-maxY, maxY))
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                picture?.let {
                    Image(
                        it, null,
                        Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y },
                        contentScale = ContentScale.Fit,
                    )
                }
                if (unreadable) Text(stringResource(MR.strings.glass_compare_no_page), color = Glass.secondary, fontSize = Glass.body)
                val showing = if (holding) "original" else shown
                val v = versions[showing]
                Text(
                    label(showing) + if (showing != "original" && v?.phase != Phase.Ready) " · " + (v?.let { stateLine(it, showing) } ?: "") else "",
                    Modifier.align(Alignment.TopStart).padding(12.dp).background(Glass.imageScrim).padding(horizontal = 10.dp, vertical = 4.dp),
                    color = Glass.onImage, fontSize = Glass.caption,
                )
            }
        }
        val panel: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier.background(Glass.panel).padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(MR.strings.glass_compare_title), fontSize = Glass.heading, fontFamily = Glass.font)
                    Text(stringResource(MR.strings.glass_compare_page, page.number), Modifier.weight(1f), color = Glass.secondary, fontSize = Glass.body)
                    if (pages.size > 1) {
                        GlassChip(stringResource(MR.strings.glass_compare_other), selected = false, onClick = { which = (which + 1) % pages.size; shown = "original"; zoom = 1f; pan = Offset.Zero })
                    }
                }
                GlassToggleRow(stringResource(MR.strings.glass_compare_clean), clean, { clean = it })
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    GlassCap(stringResource(MR.strings.glass_compare_versions))
                    compareChoices(hasPc).forEach { model ->
                        val v = versions[model]
                        val on = model == shown
                        Row(
                            Modifier.fillMaxWidth().height(56.dp).clickable { shown = model },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(Modifier.width(3.dp).height(32.dp).background(if (on) Glass.ice else Glass.page.copy(alpha = 0f)))
                            Column(Modifier.weight(1f)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(label(model), fontSize = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                                    if (model == usedModel && sharperOn && model != "original" && onUsed != null) {
                                        Text(stringResource(MR.strings.glass_compare_in_use), color = Glass.ice, fontSize = Glass.caption)
                                    }
                                }
                                v?.let { Text(stateLine(it, model), color = Glass.secondary, fontSize = Glass.caption) }
                            }
                            if (v != null && (v.phase == Phase.Failed || v.phase == Phase.Silent)) {
                                GlassChip(stringResource(MR.strings.glass_compare_retry), selected = false, onClick = { scope.launch(Dispatchers.IO) { start(model) } })
                            }
                        }
                    }
                    if (hasPc && pcBusy) Text(stringResource(MR.strings.glass_compare_pc_busy), color = Glass.secondary, fontSize = Glass.caption, modifier = Modifier.padding(top = 4.dp))
                    if (!hasPc) Text(stringResource(MR.strings.glass_compare_no_pc), color = Glass.secondary, fontSize = Glass.caption, modifier = Modifier.padding(top = 4.dp))
                    originalBitmap?.let {
                        if (!PageUpscaler.shouldUpscale(it.width, it.height, maxSide)) {
                            Text(stringResource(MR.strings.glass_compare_large), color = Glass.secondary, fontSize = Glass.caption, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                    Text(stringResource(MR.strings.glass_compare_hint), color = Glass.secondary, fontSize = Glass.caption, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
                }
                if (onUsed == null) Text(stringResource(MR.strings.glass_compare_no_use), color = Glass.secondary, fontSize = Glass.caption, modifier = Modifier.padding(bottom = 8.dp))
                if (onUsed != null) compareUse(shown)?.let { model ->
                    GlassWideButton(
                        stringResource(MR.strings.glass_compare_use, label(model)),
                        onClick = {
                            prefs.sharperPagesModel().set(model)
                            prefs.sharperPagesDenoise().set(clean)
                            prefs.sharperPages().set(true)
                            onUsed()
                        },
                        primary = true,
                    )
                }
                GlassWideButton(stringResource(MR.strings.glass_compare_close), onClick = onClose, Modifier.padding(top = 8.dp))
            }
        }
        Box(Modifier.fillMaxSize().background(Glass.page).windowInsetsPadding(WindowInsets.systemBars)) {
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    pageArea(Modifier.weight(1f).fillMaxHeight())
                    panel(Modifier.width(380.dp).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    pageArea(Modifier.weight(1f).fillMaxWidth())
                    panel(Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
    }
}

/** The PC helper's /health says someone uses the PC (it then works a quarter of the time); false when it can't be asked. */
private fun pcPlaying(pc: String, token: String): Boolean = runCatching {
    val c = java.net.URL("http://${pc.trim().substringAfter("://").trimEnd('/')}/health").openConnection() as java.net.HttpURLConnection
    c.connectTimeout = 2_000
    c.readTimeout = 2_000
    c.setRequestProperty("X-Token", token.trim())
    try { org.json.JSONObject(c.inputStream.bufferedReader().readText()).optBoolean("playing") } finally { c.disconnect() }
}.getOrDefault(false)
