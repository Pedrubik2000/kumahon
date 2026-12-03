@file:Suppress("ktlint:standard:no-wildcard-imports")

package eu.kanade.tachiyomi.ui.dictionary

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.composed
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chimahon.LookupResult
import chimahon.audio.WordAudioService
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassIcon
import eu.kanade.tachiyomi.ui.glass.popup.CharacterTop
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kumahub.glossary.GlossaryNodes
import kumahub.glossary.GlossaryTree
import kumahub.glossary.GlossaryTree.Block
import kumahub.glossary.GlossaryTree.Inline
import kumahub.glossary.Reading
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * The word popup's dictionary entries drawn natively (mockup "A · Compact list"), replacing the dictionary WebView. The first
 * dictionary of each entry is open, the others are one header row; the Glass look (square, no outlines) in both modes.
 * What the page did through JS bridges is plain Kotlin here: Mine = [onAnki] (the popup's performAnkiLookup), audio = [WordAudioPlayer],
 * a tap on a word = [onLookup], the arrows / dictionary chips of the Glass card = [NativeEntriesController.step] / [NativeEntriesController.jump].
 */
internal class NativeEntriesController(context: Context) {
    val list = LazyListState()

    /** Long-press on a dictionary header: that dictionary is the one a card is made from (entry index to dictionary name). */
    val selectedDict: SnapshotStateMap<Int, String> = mutableStateMapOf()
    private val player = WordAudioPlayer(context)
    var jump: (String) -> Unit = {}
    var step: (Int) -> Unit = {}

    fun audio(expression: String, reading: String) = player.play(expression, reading)
    fun release() { player.cancel(); player.stop() }

    companion object {
        /** The visible popup's entries: the volume keys step through them. */
        @Volatile var top: NativeEntriesController? = null
    }
}

/** Word audio: the first source that has the word (what the page's speaker button played). */
internal class WordAudioPlayer(private val context: Context) {
    private val service: WordAudioService by Injekt.injectLazy()
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var job: Job? = null
    private var player: android.media.MediaPlayer? = null
    private var fd: ParcelFileDescriptor? = null

    fun play(term: String, reading: String) {
        job?.cancel()
        job = scope.launch {
            try {
                val found = service.findWordAudio(term, reading)
                if (found.isEmpty()) {
                    if (service.localAccessLost && !hintShown) {
                        hintShown = true
                        android.widget.Toast.makeText(context, "Access to android.db was lost — pick it again in Settings > Dictionary", android.widget.Toast.LENGTH_LONG).show()
                    }
                    return@launch
                }
                val url = found.first().url
                stop()
                val p = android.media.MediaPlayer().also { player = it }
                if (url.startsWith("chimahon-local://")) {
                    val uri = Uri.parse(url)
                    val source = uri.host ?: return@launch
                    val path = uri.path?.substring(1) ?: return@launch
                    val pfd = withContext(Dispatchers.IO) { service.getAudioDataFd(path, source) } ?: return@launch
                    fd = pfd
                    p.setDataSource(pfd.fileDescriptor)
                } else p.setDataSource(url)
                p.setOnPreparedListener { it.start() }
                p.prepareAsync()
            } catch (e: Exception) {
                android.util.Log.e("WordAudioPlayer", "Error playing audio for $term", e)
            }
        }
    }

    fun cancel() { job?.cancel() }

    fun stop() {
        runCatching { player?.release() }
        player = null
        runCatching { fd?.close() }
        fd = null
    }

    private companion object { @Volatile var hintShown = false } // once per app session
}

private class Dict(val name: String, val label: String, val raws: List<String>, val firstMeaning: String, val senses: Int)

private sealed interface ER {
    val key: String
    class Head(val entry: Int) : ER { override val key = "h$entry" }
    class Header(val entry: Int, val dict: Dict, val open: Boolean) : ER { override val key = "d$entry|${dict.name}" }
    class Body(val entry: Int, val dict: Dict, val first: Boolean) : ER { override val key = "b$entry|${dict.name}" }
    class Kanji(val index: Int, val json: org.json.JSONObject) : ER { override val key = "k$index" }
    class Ai(val word: String, val reading: String) : ER { override val key = "ai" }
    class Note(val text: String) : ER { override val key = "note" }
}

private fun dictsOf(r: LookupResult, priority: Map<String, Int>, series: Set<String>): List<Dict> {
    val ordered = r.term.glossaries.withIndex()
        .sortedWith(compareBy({ priority[it.value.dictName] ?: Int.MAX_VALUE }, { it.index })).map { it.value }
    return ordered.groupBy { it.dictName }.map { (name, gs) ->
        val label = chimahon.chardict.CharacterEntry.sourceLabel(name, gs.first().glossary, series)
        val first = GlossaryNodes.meaningLines(GlossaryNodes.build(gs.first().glossary)).firstOrNull().orEmpty()
        val senses = gs.sumOf { g -> countSenses(GlossaryTree.parse(g.glossary)) }
        Dict(name, label, gs.map { it.glossary }, first, senses.coerceAtLeast(1))
    }
}

private fun countSenses(blocks: List<Block>): Int {
    val groups = (blocks.firstOrNull() as? GlossaryTree.ListBlock)?.takeIf { it.role == "sense-groups" }
    return groups?.items?.count { (it.blocks.singleOrNull() as? GlossaryTree.Box)?.role == "sense-group" } ?: 1
}

@Composable
internal fun NativeDictionaryEntries(
    results: List<LookupResult>,
    entryJsons: List<String>?,
    media: Map<String, String>,
    controller: NativeEntriesController,
    profile: chimahon.anki.AnkiProfile,
    existingExpressions: Set<String>,
    placeholder: String,
    /** The Glass card above draws the first entry's headword, pitch, audio and Mine. */
    cardOwnsFirst: Boolean,
    wordAudioEnabled: Boolean,
    autoplay: Boolean,
    fontSize: Int,
    showPitchDiagram: Boolean,
    showPitchNumber: Boolean,
    showPitchText: Boolean,
    /** kumapie's "AI sense" box before the first entry's dictionaries (popups that use kumapie's provider, and the Dictionary tab). */
    aiSense: Boolean,
    readyKey: Any,
    onAnki: (Int, Int?, String?, String?, Boolean) -> Unit,
    /** A tapped word to look up: the text from the tap on, and the tap's place in dp inside this view. */
    onLookup: ((String, Float, Float, String?, Int?, String?) -> Unit)?,
    onReady: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val series = remember(context) { chimahon.chardict.CharacterDictionary.seriesNames(context) }
    val priority = remember(profile.dictionaryOrder) { profile.dictionaryOrder.map { getDictionaryTitle(context, it) }.distinct().withIndex().associate { it.value to it.index } }
    // parsing every glossary is not for the main thread
    val produced by produceState<Pair<List<LookupResult>, List<List<Dict>>>?>(null, results, priority) { value = withContext(Dispatchers.Default) { results to results.map { dictsOf(it, priority, series) } } }
    // only the dictionaries made for THESE results count: until then nothing is drawn (no old word, no empty note)
    val dictsReady = produced?.first === results
    val dicts = if (dictsReady) produced!!.second else emptyList()
    LaunchedEffect(results) { controller.selectedDict.clear(); controller.list.scrollToItem(0) }
    // open / closed per "entry|dictionary"; the first dictionary of each entry starts open (Pedro, 2026-12-03)
    val closed = remember(results, entryJsons) { mutableStateMapOf<String, Boolean>() }
    fun isOpen(entry: Int, d: Dict, i: Int) = closed["$entry|${d.name}"]?.not() ?: (i == 0)

    val rows = ArrayList<ER>()
    if (dictsReady) results.indices.forEach { i ->
        if (!(i == 0 && cardOwnsFirst)) rows += ER.Head(i)
        if (i == 0 && aiSense) rows += ER.Ai(results[0].term.expression, results[0].term.reading)
        dicts.getOrNull(i).orEmpty().forEachIndexed { di, d ->
            val open = isOpen(i, d, di)
            rows += ER.Header(i, d, open)
            if (open) rows += ER.Body(i, d, di == 0)
        }
    }
    entryJsons?.forEachIndexed { i, j -> runCatching { org.json.JSONObject(j).optJSONObject("kanji") }.getOrNull()?.let { rows += ER.Kanji(i, it) } }
    if (rows.isEmpty() && dictsReady && placeholder.isNotEmpty()) rows += ER.Note(placeholder)

    // the arrows and the Glass card's dictionary chips
    val scope = rememberCoroutineScope()
    val list = controller.list
    val rowsNow by rememberUpdatedState(rows.toList())
    val resultsNow by rememberUpdatedState(results)
    SideEffect {
        controller.step = { delta ->
            fun entryOf(r: ER) = when (r) { is ER.Head -> r.entry; is ER.Header -> r.entry; is ER.Body -> r.entry; else -> -1 }
            val entryStarts = rowsNow.indices.filter { entryOf(rowsNow[it]) >= 0 && (it == 0 || entryOf(rowsNow[it - 1]) != entryOf(rowsNow[it])) }
            if (resultsNow.size > 1) {
                val here = entryStarts.indexOfLast { it <= list.firstVisibleItemIndex }.coerceAtLeast(0)
                val to = (here + delta).coerceIn(0, entryStarts.lastIndex.coerceAtLeast(0))
                if (entryStarts.isNotEmpty()) scope.launch { list.animateScrollToItem(entryStarts[to]) }
            } else scope.launch { list.animateScrollBy(delta * list.layoutInfo.viewportSize.height * 0.8f) }
        }
        controller.jump = { name ->
            val key = "0|$name"
            closed[key] = false
            scope.launch {
                // the row exists once the dictionary is open: wait a frame for the list to be rebuilt
                androidx.compose.runtime.withFrameNanos { }
                val at = rowsNow.indexOfFirst { it is ER.Header && it.entry == 0 && it.dict.name == name }
                if (at >= 0) list.animateScrollToItem(at)
            }
        }
    }
    // the first entry's word, said when a lookup lands (the page did the same)
    LaunchedEffect(results.firstOrNull()) {
        val t = results.firstOrNull()?.term
        if (autoplay && wordAudioEnabled && t != null) controller.audio(t.expression, t.reading)
    }
    LaunchedEffect(readyKey, results, entryJsons, dictsReady) { if (dictsReady) onReady() }
    DisposableEffect(controller) { onDispose { controller.release() } }

    val originRoot = remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val density = LocalDensity.current
    val look = if (onLookup == null) null else { word: String, pos: androidx.compose.ui.geometry.Offset, sentence: String?, offset: Int? ->
        onLookup(word, (pos.x - originRoot.value.x) / density.density, (pos.y - originRoot.value.y) / density.density, sentence, offset, null)
    }
    val kanji = if (onLookup == null) null else { word: String, pos: androidx.compose.ui.geometry.Offset ->
        onLookup(word, (pos.x - originRoot.value.x) / density.density, (pos.y - originRoot.value.y) / density.density, null, null, "kanji")
    }
    val ctx = remember(media, look, fontSize) { Ctx(media, look, fontSize) }
    val hasAnki = profile.ankiEnabled
    LazyColumn(
        modifier.onGloballyPositioned { originRoot.value = it.positionInRoot() },
        state = list,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
    ) {
        items(rows.size, key = { rows[it].key }) { n ->
            when (val row = rows[n]) {
                is ER.Head -> {
                    val r = results[row.entry]
                    EntryHead(
                        r, ctx, wordAudioEnabled, hasAnki, Triple(showPitchDiagram, showPitchNumber, showPitchText), kanji, added = r.term.expression in existingExpressions, preventDuplicate = profile.ankiDupAction == "prevent",
                        audio = { controller.audio(r.term.expression, r.term.reading) },
                        mine = { onAnki(row.entry, -1, controller.selectedDict[row.entry].orEmpty(), "", false) },
                        open = { onAnki(row.entry, -1, controller.selectedDict[row.entry].orEmpty(), "", true) },
                    )
                }
                is ER.Header -> DictHeader(
                    row.dict, row.open, selected = controller.selectedDict[row.entry] == row.dict.name,
                    toggle = { closed["${row.entry}|${row.dict.name}"] = row.open },
                    select = { if (controller.selectedDict[row.entry] == row.dict.name) controller.selectedDict.remove(row.entry) else controller.selectedDict[row.entry] = row.dict.name },
                )
                is ER.Ai -> AiSenseBox(row.word, row.reading)
                is ER.Body -> CompositionLocalProvider(LocalDictName provides row.dict.name) {
                    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                        for (raw in row.dict.raws) {
                            // a character entry: the face, name, chips and series first (the quick card's layout), then its senses
                            chimahon.chardict.CharacterEntry.card(raw)?.let { ch ->
                                val r = results[row.entry]
                                CharacterTop(
                                    r.term.expression, r.term.reading, r.matched, row.dict.name, ch, media, Glass.ink, wordAudioEnabled,
                                    { controller.audio(r.term.expression, r.term.reading) }, full = true, showHeadword = !(row.entry == 0 && cardOwnsFirst),
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                            val tree = remember(raw) { GlossaryTree.parse(raw) }
                            Blocks(tree, ctx, Modifier, first = row.first)
                        }
                    }
                }
                is ER.Kanji -> KanjiCard(row.json)
                is ER.Note -> Text(row.text, color = Glass.secondary, fontSize = Glass.body, modifier = Modifier.padding(vertical = 12.dp))
            }
        }
    }
}

private class Ctx(val media: Map<String, String>, val look: ((String, androidx.compose.ui.geometry.Offset, String?, Int?) -> Unit)?, val fontSize: Int)

// ── headword row of an entry the card does not draw ────────────────────────

@Composable
private fun EntryHead(r: LookupResult, ctx: Ctx, audioOn: Boolean, ankiOn: Boolean, pitch: Triple<Boolean, Boolean, Boolean>, onKanji: ((String, androidx.compose.ui.geometry.Offset) -> Unit)?, added: Boolean, preventDuplicate: Boolean, audio: () -> Unit, mine: () -> Unit, open: () -> Unit) {
    val t = r.term
    Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
                for ((text, ruby) in Reading.furigana(t.expression.ifEmpty { r.matched }, t.reading)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(ruby.ifEmpty { " " }, color = Glass.secondary, fontSize = 10.sp, maxLines = 1)
                        Row {
                            for (ch in text) Text(
                                ch.toString(), color = Glass.ink, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, lineHeight = 30.sp,
                                modifier = if (onKanji != null && isKanji(ch)) Modifier.tapAt { o -> onKanji(ch.toString(), o) } else Modifier,
                            )
                        }
                    }
                }
            }
            if (audioOn) IconBox("speaker", audio, "Play audio")
            if (!(added && preventDuplicate)) IconBox(if (added) "check" else "plus", mine, if (added) "Already mined" else "Mine")
            if (ankiOn && added) IconBox("cards", open, "Open card")
        }
        eu.kanade.tachiyomi.ui.glass.popup.PitchRows(t.reading, r, pitch.first, pitch.second, pitch.third)
        val freq = t.frequencies.mapNotNull { e -> e.frequencies.firstOrNull()?.let { "${e.dictName} ${it.displayValue}" } }.take(3)
        val line = freq.joinToString("  ·  ")
        if (line.isNotEmpty()) Text(line, color = Glass.secondary, fontSize = Glass.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val steps = r.process.joinToString(" ← ") { it.name }
        if (steps.isNotEmpty()) Text(steps, color = Glass.secondary, fontSize = Glass.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun IconBox(icon: String, onClick: () -> Unit, description: String) {
    Box(Modifier.size(40.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) { GlassIcon(icon, size = 20.dp, contentDescription = description) }
}

// ── one dictionary: header row ─────────────────────────────────────────────

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DictHeader(d: Dict, open: Boolean, selected: Boolean, toggle: () -> Unit, select: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).then(if (open) Modifier else Modifier.background(Glass.soft2.copy(alpha = 0.45f)))
            .combinedClickable(onClick = toggle, onLongClick = select).height(34.dp).padding(horizontal = if (open) 0.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(d.label.uppercase(), color = if (selected) Glass.ice else Glass.ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp, maxLines = 1,
            textDecoration = if (selected) TextDecoration.Underline else null, modifier = Modifier.widthIn(max = 180.dp))
        Text(if (open) "" else d.firstMeaning, color = Glass.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (open) Spacer(Modifier.weight(1f))
        Text(if (d.senses == 1) "1 sense" else "${d.senses} senses", color = Glass.secondary, fontSize = 13.sp, maxLines = 1)
        GlassIcon(if (open) "chevDown" else "chevRight", size = 14.dp, tint = Glass.secondary)
    }
}

// ── the glossary tree ──────────────────────────────────────────────────────

@Composable
private fun Blocks(blocks: List<Block>, ctx: Ctx, modifier: Modifier = Modifier, first: Boolean = false, role: String? = null) {
    Column(modifier.fillMaxWidth()) {
        var i = 0
        while (i < blocks.size) {
            val b = blocks[i]
            if (b is GlossaryTree.Box && b.role == "example-sentence") {
                var j = i
                while (j < blocks.size && (blocks[j] as? GlossaryTree.Box)?.role == "example-sentence") j++
                Examples(blocks.subList(i, j).map { it as GlossaryTree.Box }, ctx, open = first)
                i = j
                continue
            }
            BlockView(b, ctx, first, role)
            i++
        }
    }
}

@Composable
private fun BlockView(b: Block, ctx: Ctx, first: Boolean, role: String?) {
    when (b) {
        is GlossaryTree.Para -> ParaView(b, ctx, role)
        is GlossaryTree.Box -> when {
            b.role == "attribution" -> Text(
                b.blocks.joinToString(" ") { (it as? GlossaryTree.Para)?.text.orEmpty() },
                color = Glass.secondary, fontSize = 11.sp, modifier = Modifier.padding(start = 20.dp, top = 4.dp),
            )
            b.role == "forms" -> Forms(b, ctx)
            b.summary != null -> Fold(b.summary!!.text, b.open || first, ctx) { Blocks(b.blocks, ctx, Modifier.padding(start = 18.dp), first) }
            b.role == "sense-group" -> SenseGroup(b, ctx, first)
            else -> Blocks(b.blocks, ctx, Modifier, first, b.role)
        }
        is GlossaryTree.ListBlock -> ListView(b, ctx, first)
        is GlossaryTree.Table -> TableView(b, ctx)
    }
}

@Composable
private fun ListView(l: GlossaryTree.ListBlock, ctx: Ctx, first: Boolean) {
    if (l.role == "glossary") { // meanings of a sense: one line, joined
        ParaView(GlossaryTree.Para(joinItems(l)), ctx, null)
        return
    }
    Column(Modifier.fillMaxWidth()) {
        l.items.forEachIndexed { n, item ->
            val box = item.blocks.singleOrNull() as? GlossaryTree.Box
            if (box?.role == "forms") { Forms(box, ctx); return@forEachIndexed }
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                val marker = item.marker ?: if (l.ordered) "${n + 1}." else "•"
                Text(marker, color = Glass.ice, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.widthIn(min = 20.dp).padding(end = 6.dp))
                Blocks(item.blocks, ctx, Modifier.weight(1f), first = first && n == 0)
            }
        }
    }
}

/** A sense group: the part-of-speech pills and the meanings on one flowing line, then the rest (extra info, examples). */
@Composable
private fun SenseGroup(box: GlossaryTree.Box, ctx: Ctx, first: Boolean) {
    val tags = ArrayList<Inline>()
    val rest = ArrayList<Block>()
    var line: List<Inline>? = null
    for (b in box.blocks) {
        if (line == null && b is GlossaryTree.Para && b.inlines.all { it is GlossaryTree.Tag || (it is GlossaryTree.Text && it.text.isBlank()) }) { tags += b.inlines; continue }
        val sense = (b as? GlossaryTree.Box)?.takeIf { it.role == "sense" }
        val glossary = sense?.blocks?.firstOrNull() as? GlossaryTree.ListBlock
        if (line == null && glossary != null && glossary.role == "glossary") {
            line = joinItems(glossary)
            rest += sense.blocks.drop(1)
        } else rest += b
    }
    Column(Modifier.fillMaxWidth()) {
        ParaView(GlossaryTree.Para(tags + GlossaryTree.Text(" ") + (line ?: emptyList())), ctx, null)
        if (rest.isNotEmpty()) Blocks(rest, ctx, Modifier.padding(start = 4.dp), first)
    }
}

private fun joinItems(l: GlossaryTree.ListBlock): List<Inline> {
    val out = ArrayList<Inline>()
    for (item in l.items) {
        val inl = item.blocks.filterIsInstance<GlossaryTree.Para>().flatMap { it.inlines }
        if (inl.isEmpty()) continue
        if (out.isNotEmpty()) out += GlossaryTree.Text("; ")
        out += inl
    }
    return out
}

@Composable
private fun Fold(title: String, open0: Boolean, ctx: Ctx, body: @Composable () -> Unit) {
    var open by remember { mutableStateOf(open0) }
    Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(start = 20.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        GlassIcon(if (open) "chevDown" else "chevRight", size = 12.dp, tint = Glass.secondary)
        Text(title, color = Glass.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (open) body()
}

@Composable
private fun Examples(boxes: List<GlossaryTree.Box>, ctx: Ctx, open: Boolean) {
    Fold(if (boxes.size == 1) "1 example" else "${boxes.size} examples", open, ctx) {
        Column(Modifier.padding(start = 38.dp, bottom = 4.dp)) { for (b in boxes) Blocks(b.blocks, ctx, Modifier, false, "example-sentence") }
    }
}

@Composable
private fun Forms(box: GlossaryTree.Box, ctx: Ctx) {
    val table = box.blocks.filterIsInstance<GlossaryTree.Table>().firstOrNull()
    val heads = table?.rows?.firstOrNull()?.map { c -> c.blocks.joinToString("") { (it as? GlossaryTree.Para)?.text.orEmpty() } }.orEmpty().filter { it.isNotBlank() }
    Fold("Forms · " + heads.take(2).joinToString(" · ") + if (heads.size > 2) " …" else "", false, ctx) {
        Column(Modifier.padding(start = 18.dp)) { for (b in box.blocks) BlockView(b, ctx, false, null) }
    }
}

@Composable
private fun TableView(t: GlossaryTree.Table, ctx: Ctx) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        t.rows.forEachIndexed { n, row ->
            Row(Modifier.fillMaxWidth().then(if (n % 2 == 1) Modifier.background(Glass.soft2.copy(alpha = 0.3f)) else Modifier)) {
                for (c in row) Box(Modifier.weight(c.colSpan.toFloat()).padding(horizontal = 4.dp, vertical = 2.dp)) {
                    Blocks(c.blocks, ctx)
                }
            }
        }
    }
}

// ── text: a paragraph of inlines ───────────────────────────────────────────

private fun scanBoundary(c: Char) = c in "、。！？!?「」『』【】（）()［］〔〕…\n　 ,.;:" || c.isWhitespace()

/** The text from [offset] on, up to the first boundary: what the lookup is asked (it finds the longest word at its start). */
private fun lookupAt(text: String, offset: Int): String? {
    if (offset !in text.indices) return null
    val c = text[offset]
    if (scanBoundary(c) || c.code < 128) return null
    val end = (offset until minOf(text.length, offset + 24)).firstOrNull { scanBoundary(text[it]) } ?: minOf(text.length, offset + 24)
    return text.substring(offset, end).ifBlank { null }
}

@Composable
private fun ParaView(p: GlossaryTree.Para, ctx: Ctx, role: String?) {
    val base = when (role) {
        "example-sentence" -> 16f
        else -> ctx.fontSize.coerceIn(12, 24).toFloat() - 1f
    }
    val colour = if (role == "example-sentence-b") Glass.secondary else Glass.ink
    val size = (if (role == "example-sentence-b") 13f else base).sp
    val hasRuby = p.inlines.any { it is GlossaryTree.Text && it.reading != null }
    val sentence = p.text.takeIf { it.isNotBlank() }
    if (hasRuby) RubyLine(p, ctx, size, colour, sentence) else PlainLine(p, ctx, size, colour, sentence)
}

private fun isKanji(c: Char) = c in '\u4E00'..'\u9FFF' || c in '\u3400'..'\u4DBF' || c == '々'

private const val LINK = "link"

/** A tap with its place in the window (the popup turns it into where a nested popup opens). */
private fun Modifier.tapAt(onTap: (androidx.compose.ui.geometry.Offset) -> Unit): Modifier = composed {
    var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    onGloballyPositioned { origin = it.positionInRoot() }.pointerInput(Unit) { detectTapGestures { onTap(origin + it) } }
}

@Composable
private fun PlainLine(p: GlossaryTree.Para, ctx: Ctx, size: androidx.compose.ui.unit.TextUnit, colour: Color, sentence: String?) {
    val text = buildAnnotatedString {
        for (n in p.inlines) when (n) {
            is GlossaryTree.Text -> {
                val c = if (n.link != null) Glass.ice else colour
                pushStringAnnotation(LINK, n.link.orEmpty())
                withStyle(SpanStyle(
                    color = c, fontWeight = if (n.bold) FontWeight.Bold else null, fontStyle = if (n.italic) FontStyle.Italic else null,
                    fontSize = size * n.size, textDecoration = when { n.strike -> TextDecoration.LineThrough; n.underline -> TextDecoration.Underline; else -> null },
                )) { append(n.text) }
                pop()
            }
            is GlossaryTree.Tag -> withStyle(SpanStyle(color = Glass.secondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, background = Glass.soft2.copy(alpha = 0.6f))) { append(" ${n.text} ") }.also { append(" ") }
            GlossaryTree.Break -> append("\n")
            is GlossaryTree.Img -> {}
        }
    }
    val images = p.inlines.filterIsInstance<GlossaryTree.Img>().filter { !it.em }
    if (text.text.isNotBlank()) {
        var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
        var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        Text(
            text, fontSize = size, color = colour, lineHeight = size * 1.45f, onTextLayout = { layout = it },
            modifier = Modifier.padding(vertical = 1.dp).onGloballyPositioned { origin = it.positionInRoot() }.pointerInput(ctx, text) {
                detectTapGestures { pos ->
                    val l = layout ?: return@detectTapGestures
                    val at = l.getOffsetForPosition(pos)
                    val link = text.getStringAnnotations(LINK, at, at).firstOrNull()?.item?.takeIf { it.isNotEmpty() }
                    val word = link ?: lookupAt(text.text, at)
                    if (word != null) ctx.look?.invoke(word, origin + pos, if (link != null) null else text.text, if (link != null) null else at)
                }
            },
        )
    }
    for (img in images) MediaImage(img, ctx)
}

/** A line with furigana: one cell per character (ruby cells carry their reading), the way the page drew it; a tap looks up the text from that character on. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RubyLine(p: GlossaryTree.Para, ctx: Ctx, size: androidx.compose.ui.unit.TextUnit, colour: Color, sentence: String?) {
    val flat = p.text
    var pos = 0
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        for (n in p.inlines) when (n) {
            is GlossaryTree.Text -> {
                val start = pos
                pos += n.text.length
                val c = if (n.link != null) Glass.ice else colour
                val weight = if (n.bold) FontWeight.Bold else null
                if (n.reading != null) RubyCell(n.text, n.reading!!, size * n.size, c, weight, Modifier.tapAt { o -> (n.link ?: lookupAt(flat, start))?.let { w -> ctx.look?.invoke(w, o, if (n.link != null) null else sentence, if (n.link != null) null else start) } })
                else n.text.forEachIndexed { k, ch ->
                    Text(ch.toString(), color = c, fontSize = size * n.size, fontWeight = weight, lineHeight = size * 2.2f,
                        modifier = Modifier.tapAt { o -> (n.link ?: lookupAt(flat, start + k))?.let { w -> ctx.look?.invoke(w, o, if (n.link != null) null else sentence, if (n.link != null) null else start + k) } })
                }
            }
            is GlossaryTree.Tag -> pos += n.text.length
            GlossaryTree.Break -> pos += 1
            is GlossaryTree.Img -> {}
        }
    }
}

@Composable
private fun RubyCell(base: String, reading: String, size: androidx.compose.ui.unit.TextUnit, colour: Color, weight: FontWeight?, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(reading, color = Glass.secondary, fontSize = size * 0.55f, maxLines = 1, lineHeight = size * 0.7f)
        Text(base, color = colour, fontSize = size, fontWeight = weight, maxLines = 1, lineHeight = size * 1.2f)
    }
}

@Composable
private fun MediaImage(img: GlossaryTree.Img, ctx: Ctx) {
    val dict = LocalDictName.current
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, img.path, dict, ctx.media) {
        value = withContext(Dispatchers.IO) {
            ctx.media["$dict\u0000${img.path}"]?.substringAfter("base64,", "")?.takeIf { it.isNotEmpty() }?.let {
                runCatching { android.util.Base64.decode(it, android.util.Base64.DEFAULT).let { b -> android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() } }.getOrNull()
            }
        }
    }
    bmp?.let { Image(it, img.title, Modifier.padding(vertical = 4.dp).heightIn(max = 220.dp)) }
}

internal val LocalDictName = compositionLocalOf { "" }

// ── a kanji entry (type "kanji" lookups) ────────────────────────────────────

@Composable
private fun KanjiCard(k: org.json.JSONObject) {
    fun list(key: String) = k.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(k.optString("character"), color = Glass.ink, fontSize = 48.sp, fontWeight = FontWeight.Bold)
            Column {
                list("onyomi").takeIf { it.isNotEmpty() }?.let { Text("音 " + it.joinToString("、"), color = Glass.ink, fontSize = Glass.body) }
                list("kunyomi").takeIf { it.isNotEmpty() }?.let { Text("訓 " + it.joinToString("、"), color = Glass.ink, fontSize = Glass.body) }
                Text(k.optString("dictName").uppercase(), color = Glass.secondary, fontSize = 11.sp, letterSpacing = 0.8.sp)
            }
        }
        list("definitions").forEach { Text(it, color = Glass.ink, fontSize = Glass.body) }
        k.optJSONObject("stats")?.let { s -> s.keys().asSequence().joinToString("  ·  ") { "$it ${s.optString(it)}" } }?.takeIf { it.isNotEmpty() }
            ?.let { Text(it, color = Glass.secondary, fontSize = Glass.caption) }
    }
}

// ── kumapie's "AI sense": check first, box with a placeholder, then the vote (what the page drew; the same requests through KumapieColours) ──

private fun truthy(v: Any?) = !(v == null || v == org.json.JSONObject.NULL || v == false || v == 0 || v == "")

@Composable
private fun AiSenseBox(word: String, reading: String) {
    val context = LocalContext.current
    // null: nothing to show; "wait": the placeholder; else the answer
    var shown by remember(word, reading) { mutableStateOf<Any?>(null) }
    LaunchedEffect(word, reading) {
        suspend fun ask(check: Boolean) = withContext(Dispatchers.IO) {
            runCatching {
                org.json.JSONObject(chimahon.ocr.KumapieColours.call(context, org.json.JSONObject().put("action", "sense").put("word", word).put("reading", reading).put("check", check).toString()))
            }.getOrNull()
        }
        val check = ask(true) ?: return@LaunchedEffect
        if (check.has("error") && truthy(check.opt("error")) || !truthy(check.opt("pick"))) return@LaunchedEffect
        shown = "wait"
        shown = ask(false) ?: "null"
    }
    val a = shown ?: return
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).background(Color(0xFF7BC47F).copy(alpha = 0.10f)).padding(start = 10.dp, top = 6.dp, end = 10.dp, bottom = 6.dp)) {
        val dim = Glass.secondary
        when {
            a == "wait" -> Text("AI: picking the meaning in this line…", color = dim, fontSize = 13.sp)
            a !is org.json.JSONObject || truthy(a.opt("error")) -> Text("AI: couldn't ask the PC.", color = dim, fontSize = 13.sp)
            a.optJSONObject("sense") == null -> Text("AI: no clear meaning in this line.", color = dim, fontSize = 13.sp)
            else -> {
                val sense = a.getJSONObject("sense")
                Text("✓ " + sense.optString("es"), color = Glass.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                if (sense.optString("ja").isNotEmpty()) Text(sense.optString("ja"), color = Glass.ink, fontSize = 14.sp)
                sense.optJSONArray("ex")?.let { ex -> for (i in 0 until minOf(2, ex.length())) Text(ex.optString(i), color = dim, fontSize = 13.sp) }
            }
        }
    }
}
