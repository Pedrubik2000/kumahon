package kumahon.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import chimahon.LookupResult
import chimahon.lookup.LookupEnv
import chimahon.lookup.LookupSession
import chimahon.lookup.LookupState
import chimahon.lookup.LookupSource
import chimahon.mine.KumapieWire
import chimahon.mine.MineCard
import chimahon.mine.MineResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kumahub.glossary.GlossaryNodes
import kumahub.srs.CardWire
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

fun mineToKumapie(api: KumapieCards, card: MineCard, meaning: String, picture: java.io.File? = null, now: Long = System.currentTimeMillis()): MineResult {
    val offline = MineResult.Failed(KumapieCards.OFFLINE)
    val have = api.state(card.word, card.reading) ?: return offline
    val fresh = !have.optBoolean("exists")
    val key = if (!fresh) have.getString("key") else {
        val w = KumapieWire.card(card, meaning, picture?.name, now) ?: return MineResult.Failed(LookupHost.FAILED)
        (api.mine(CardWire.json(w), listOfNotNull(picture?.path)) ?: return offline).getString("key")
    }
    if (card.sentence.isNotBlank()) api.addContext(key, card.word, KumapieWire.context(card, picture?.path, now)) ?: return offline
    return MineResult.Added(0, fresh, own = true)
}

fun meaningOf(r: LookupResult): String =
    r.term.glossaries.flatMap { GlossaryNodes.meaningLines(GlossaryNodes.build(it.glossary)) }.joinToString("\n")

class LookupHost(
    private val store: LookupSource,
    private val cards: KumapieCards,
    private val scope: CoroutineScope,
    private val title: String,
    private val volume: String,
    private val hasDictionaries: () -> Boolean = { true },
    val addDictionaries: () -> Unit = {},
    private val picture: (Int) -> ByteArray? = { null },
    private val pictureDir: java.io.File? = null,
) {
    val session = LookupSession(scope, false, Dispatchers.Default)
    private val env = LookupEnv(store, false, { it }, null, {})
    var open by mutableStateOf<OcrHit?>(null)
        private set
    val marks = mutableStateMapOf<String, String>()
    var anyDictionary by mutableStateOf(true)
        private set
    @Volatile var bounds: Rect? = null
    @Volatile private var epoch = 0
    private val serial = Dispatchers.IO.limitedParallelism(1)

    fun matchLength(text: String): Int? = runCatching { store.lookup(text).results.firstOrNull()?.matched?.length }.getOrNull()?.takeIf { it > 0 }

    fun show(hit: OcrHit) {
        if (open?.key == hit.key) return
        session.clear()
        marks.clear()
        open = hit
        epoch++
        scope.launch(Dispatchers.IO) { anyDictionary = hasDictionaries() }
        session.push(hit.text, env, false, hit.sentence, hit.offset)
    }

    fun close() {
        open = null
        bounds = null
        epoch++
        session.clear()
    }

    fun escape() {
        if (session.stack.activeIndex > 0) session.back() else close()
    }

    fun word(text: String) {
        val hit = open ?: return
        val mine = epoch
        scope.launch(serial) { if (mine == epoch) session.push(text, env, true, hit.sentence, hit.offset) }
    }

    fun keyOf(r: LookupResult) = "${r.term.expression}|${r.term.reading}"

    suspend fun check(results: List<LookupResult>) = withContext(Dispatchers.IO) {
        for (r in results) if (runCatching { cards.state(r.term.expression, r.term.reading)?.optBoolean("exists") }.getOrNull() == true) marks.putIfAbsent(keyOf(r), IN_CARDS)
    }

    fun mine(r: LookupResult) {
        val hit = open ?: return
        val key = keyOf(r)
        if (marks[key] == ADDED || marks[key] == IN_CARDS) return
        marks[key] = ADDING
        scope.launch {
            val card = MineCard(r.term.expression, r.term.reading, hit.sentence, title, volume, null)
            val res = withContext(Dispatchers.IO) { runCatching { mineToKumapie(cards, card, meaningOf(r), pagePicture(hit.page)) }.onFailure { System.err.println("mine ${card.word}: $it") }.getOrNull() }
            marks[key] = when (res) {
                is MineResult.Added -> if (res.fresh) ADDED else IN_CARDS
                is MineResult.Failed -> res.message
                else -> FAILED
            }
        }
    }

    private fun pagePicture(page: Int): java.io.File? = runCatching {
        val dir = pictureDir ?: return null
        val jpeg = picture(page)?.let(::sceneJpeg) ?: return null
        java.io.File(dir.apply { mkdirs() }, "kumahon_${System.currentTimeMillis()}.jpg").apply { writeBytes(jpeg) }
    }.onFailure { System.err.println("mine picture: $it") }.getOrNull()

    companion object {
        const val ADDED = "Added"
        const val IN_CARDS = "In your cards"
        const val ADDING = "Adding..."
        const val FAILED = "Could not add"
    }
}

@Composable
fun LookupLayer(host: LookupHost, modifier: Modifier = Modifier) {
    val hit = host.open ?: return
    val st by host.session.state.collectAsState()
    val d = LocalDensity.current
    val pw = with(d) { 440.dp.toPx() }
    val gap = with(d) { 10.dp.toPx() }
    val maxH = with(d) { 380.dp.toPx() }
    val matched = st.stack.stack.firstOrNull()?.results?.firstOrNull()?.matched?.length ?: 1
    val anchor = hit.span(matched)
    Layout(
        modifier = modifier.fillMaxSize(),
        content = { Popup(host, st) },
    ) { ms, c ->
        val box = Size(c.maxWidth.toFloat(), c.maxHeight.toFloat())
        val w = pw.roundToInt().coerceAtMost(c.maxWidth)
        val m = ms.single().measure(Constraints(w, w, 0, maxH.coerceAtMost(box.height * 0.7f).roundToInt()))
        val at = placePopup(anchor, Size(m.width.toFloat(), m.height.toFloat()), box, gap)
        host.bounds = Rect(at, Size(m.width.toFloat(), m.height.toFloat()))
        layout(c.maxWidth, c.maxHeight) { m.place(at.x.roundToInt(), at.y.roundToInt()) }
    }
}

@Composable
private fun Popup(host: LookupHost, st: LookupState) {
    Column(Modifier.shadow(24.dp).background(Look.raised).pointerInput(Unit) { detectTapGestures { } }) {
        Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            st.stack.buildTabs().forEachIndexed { i, t ->
                Box(
                    Modifier.height(36.dp).then(if (t.active) Modifier.background(Look.softOnRaised) else Modifier).clickable { host.session.select(i) }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(t.label, color = if (t.active) Look.text else Look.quiet, fontWeight = if (t.active) FontWeight.Bold else FontWeight.Normal, maxLines = 1) }
            }
        }
        val frame = st.stack.currentFrame
        LaunchedEffect(frame?.id) { frame?.let { host.check(it.results) } }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            when {
                frame == null && st.errorMessage != null -> Text(st.errorMessage!!, color = Look.quiet)
                frame == null -> Text("Looking up...", color = Look.quiet)
                frame.results.isEmpty() && host.anyDictionary -> Text("No match.", color = Look.quiet)
                frame.results.isEmpty() -> Column {
                    Text("No dictionary is on yet.", color = Look.quiet)
                    Box(Modifier.padding(top = 12.dp).height(40.dp).background(Look.softOnRaised).clickable { host.addDictionaries() }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text("Dictionaries", fontWeight = FontWeight.Bold) }
                }
                else -> frame.results.forEach { r -> Entry(host, r, frame.mediaDataUris) }
            }
        }
    }
}

@Composable
private fun Entry(host: LookupHost, r: LookupResult, media: Map<String, String> = emptyMap()) {
    val mark = host.marks[host.keyOf(r)]
    Column(Modifier.padding(bottom = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(r.term.expression, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                if (r.term.reading.isNotBlank() && r.term.reading != r.term.expression) Text(r.term.reading, color = Look.quiet)
            }
            val done = mark == LookupHost.ADDED || mark == LookupHost.IN_CARDS
            Box(
                Modifier.height(36.dp).then(if (done || mark == LookupHost.ADDING) Modifier else Modifier.background(Look.softOnRaised).clickable { host.mine(r) }).padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) { Text(mark ?: "Add", fontWeight = FontWeight.Bold, color = if (done) Look.quiet else Look.text, maxLines = 1) }
        }
        for (g in r.term.glossaries) {
            Text(g.dictName.uppercase(), color = Look.quiet, fontSize = 11.sp, letterSpacing = 0.12.em, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
            for (line in GlossaryNodes.meaningLines(GlossaryNodes.build(g.glossary))) Words(line) { host.word(it) }
            val pictures by androidx.compose.runtime.produceState(emptyList<androidx.compose.ui.graphics.ImageBitmap>(), g, media) {
                value = withContext(Dispatchers.Default) { glossaryImages(g.dictName, g.glossary, media) }
            }
            for (b in pictures) androidx.compose.foundation.Image(b, null, Modifier.padding(top = 6.dp).widthIn(max = 200.dp).heightIn(max = 200.dp))
        }
    }
}

@Composable
private fun Words(text: String, onWord: (String) -> Unit) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text, fontSize = 15.sp, onTextLayout = { layout = it },
        modifier = Modifier.padding(vertical = 2.dp).pointerInput(text) {
            detectTapGestures { p -> layout?.let { onWord(text.substring(it.getOffsetForPosition(p).coerceIn(0, text.length))) } }
        },
    )
}

fun imagePaths(glossary: String): Set<String> {
    val text = glossary.trim()
    if (!(text.startsWith("{") || text.startsWith("[")) || !(text.contains("\"img\"") || text.contains("\"image\""))) return emptySet()
    val found = linkedSetOf<String>()
    fun walk(x: Any?) {
        when (x) {
            is JSONObject -> {
                if (x.optString("tag") == "img" || x.optString("type") == "image") (x.optString("path").ifBlank { x.optString("src") }).takeIf { it.isNotBlank() }?.let(found::add)
                x.keys().forEach { walk(x.opt(it)) }
            }
            is JSONArray -> for (i in 0 until x.length()) walk(x.opt(i))
        }
    }
    runCatching { walk(if (text.startsWith("[")) JSONArray(text) else JSONObject(text)) }
    return found
}

private val decoded = object : LinkedHashMap<String, androidx.compose.ui.graphics.ImageBitmap>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, androidx.compose.ui.graphics.ImageBitmap>) = size > 40
}

private fun decode(uri: String, max: Int = 400): androidx.compose.ui.graphics.ImageBitmap? = synchronized(decoded) { decoded[uri] } ?: runCatching {
    org.jetbrains.skia.Image.makeFromEncoded(java.util.Base64.getDecoder().decode(uri.substringAfter("base64,"))).use { img ->
        val k = minOf(1f, max.toFloat() / maxOf(img.width, img.height))
        val w = (img.width * k).toInt().coerceAtLeast(1)
        val h = (img.height * k).toInt().coerceAtLeast(1)
        org.jetbrains.skia.Surface.makeRasterN32Premul(w, h).use { s ->
            s.canvas.drawImageRect(img, org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()))
            s.makeImageSnapshot().use { it.toComposeImageBitmap() }
        }
    }
}.getOrNull()?.also { b -> synchronized(decoded) { decoded[uri] = b } }

fun glossaryImages(dict: String, glossary: String, media: Map<String, String>, max: Int = 3): List<androidx.compose.ui.graphics.ImageBitmap> {
    val nul = 0.toChar()
    return imagePaths(glossary).asSequence()
        .mapNotNull { p -> listOf(p, p.removePrefix("./"), p.removePrefix("/")).firstNotNullOfOrNull { media[dict + nul + it] } }
        .distinct().mapNotNull(::decode).take(max).toList()
}
