package kumahon.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kumahub.srs.PeerSync
import eu.kanade.tachiyomi.ui.glass.review.ReviewLogic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal object K {
    val page = Color(0xFF080808)
    val panel = Color(0xFF151515)
    val secondary = Color.White.copy(alpha = 0.62f)
    val blue = Color(0xFF6FA8FF)
    val red = Color(0xFFFF6B6B)
    val green = Color(0xFF7CC47F)
    val ice = Color(0xFF9CC9FF)
}

private val jp: FontFamily = run {
    val r = File("C:/Windows/Fonts/YuGothR.ttc")
    val b = File("C:/Windows/Fonts/YuGothB.ttc")
    if (r.isFile && b.isFile) FontFamily(Font(r, FontWeight.Normal), Font(b, FontWeight.Bold), Font(b, FontWeight.SemiBold)) else FontFamily.Default
}

enum class Tab { Home, Library, Discover, Releases, Downloads, Review, Stats, Dictionaries, Settings }

@Composable
fun App(review: ReviewModel, sync: PeerSync, syncNow: suspend () -> Boolean, initialTab: Tab = Tab.Review, cache: File = File("cache"), onFullscreen: () -> Unit = {}, isFullscreen: () -> Boolean = { false }, places: PlaceStore? = null, placed: () -> Unit = {}, kit: OcrKit? = null, pace: PcPace? = null, lib: LibraryModel? = null, covers: CoverCache? = null, fetch: FetchService? = null, titleFetch: TitleFetch? = null, releases: ReleasesModel? = null, discover: DiscoverModel? = null, libraryDir: File = File("library"), choice: SyncChoice? = null, kumapieHere: () -> Boolean = { false }, firstSync: () -> Boolean = { false }, readerPrefs: ReaderPrefs? = null, readingLog: ReadingLog? = null) {
    if (choice != null && choice.value == null) {
        ProvideTextStyle(TextStyle(fontFamily = jp, color = Color.White, fontSize = 16.sp)) { SyncPage(choice, kumapieHere, firstSync) }
        return
    }
    var tab by remember { mutableStateOf(initialTab) }
    var reading by remember { mutableStateOf<Pair<Series, File>?>(null) }
    var titleKey by remember { mutableStateOf<String?>(null) }
    var outside by remember { mutableStateOf<chimahon.anilist.AniListLibraryEntry?>(null) }
    var staffOf by remember { mutableStateOf<Pair<eu.kanade.tachiyomi.ui.glass.discover.StaffPerson, Boolean>?>(null) }
    val opener = remember(lib) {
        LinkOpener(
            manga = { e ->
                staffOf = null
                if (lib?.entries?.any { it.mediaId == e.mediaId } == true) {
                    outside = null
                    titleKey = "al:${e.mediaId}"
                } else {
                    outside = e
                }
            },
            staff = { p, adult -> staffOf = p to adult },
        )
    }
    LaunchedEffect(lib) { lib?.refresh() }
    val appScope = rememberCoroutineScope()
    val dicts = remember(kit) { kit?.let { DictionariesModel(it.dict, appScope, switched = { it.active?.pushed() }, changed = { it.hd?.pc?.dictionariesChanged() }).also { m -> m.everywhere = RemoveEverywhere(it.cards::removesDictionaries, it.cards::removeDictionary) } } }
    LaunchedEffect(dicts) { kit?.active?.onFollowed = { dicts?.refreshLater() } }
    reading?.let { (s, v) -> ReaderScreen(s.name, v, cache, { if (isFullscreen()) onFullscreen(); reading = null }, onFullscreen, places, placed, kit, pace, readerPrefs = readerPrefs, readingLog = readingLog) { if (isFullscreen()) onFullscreen(); reading = null; tab = Tab.Dictionaries; dicts?.refreshLater() }; return }
    ProvideTextStyle(TextStyle(fontFamily = jp, color = Color.White, fontSize = 16.sp)) {
        Row(Modifier.fillMaxSize().background(K.page)) {
            Rail(tab, review.session.queue.size, dicts != null, releases?.badge() ?: -1, discover != null, readingLog != null, fetch?.let { it.tick; it.queue.jobs() }?.count { it.state == chimahon.fetch.FetchJob.State.RUNNING || it.state == chimahon.fetch.FetchJob.State.QUEUED } ?: -1) { tab = it; titleKey = null; outside = null; staffOf = null }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                val shown = titleKey?.let { k -> lib?.titles()?.let { all -> all.find { it.key == k } ?: all.find { k.startsWith("dir:") && it.series?.name == k.removePrefix("dir:") } } }
                val so = staffOf
                val o = outside
                if (so != null && discover != null) StaffWorksScreen(so.first, so.second, discover, covers, opener) { staffOf = null }
                else if (o != null && discover != null) OutsideTitleScreen(o, discover, covers, opener) { outside = null }
                else if (lib != null && shown != null && (tab == Tab.Home || tab == Tab.Library || tab == Tab.Downloads || tab == Tab.Releases || tab == Tab.Discover)) TitleScreen(shown, lib, covers, pace, { titleKey = null }, titleFetch, discover?.let { d -> { id: Long -> TitleLinksSection(id, d, covers, opener) } }) { s, v -> reading = s to v }
                else when (tab) {
                    Tab.Home -> lib?.let { HomeScreen(it, covers, pace, { tab = Tab.Settings }, { t -> titleKey = t.key }) { s, v -> reading = s to v } }
                    Tab.Library -> lib?.let { LibraryScreen(it, covers) { t -> titleKey = t.key } }
                    Tab.Discover -> if (lib != null && discover != null) {
                        DiscoverScreen(discover, lib, covers) { e -> if (lib.entries.any { it.mediaId == e.mediaId }) titleKey = "al:${e.mediaId}" else outside = e }
                    }
                    Tab.Releases -> if (lib != null && releases != null) { LaunchedEffect(Unit) { releases.markSeen() }; ReleasesScreen(releases, lib, covers) { id -> titleKey = "al:$id" } }
                    Tab.Downloads -> if (lib != null && fetch != null) DownloadsScreen(fetch, lib, libraryDir) { t -> titleKey = t.key }
                    Tab.Review -> ReviewScreen(review)
                    Tab.Stats -> readingLog?.let { StatsScreen(it) }
                    Tab.Dictionaries -> dicts?.let { DictionariesScreen(it) }
                    Tab.Settings -> SettingsScreen(sync, syncNow, kit?.hd, kit?.outline, lib, choice)
                }
            }
        }
    }
}

@Composable
private fun Rail(tab: Tab, due: Int, dictionaries: Boolean, releases: Int, discover: Boolean, stats: Boolean, downloads: Int, pick: (Tab) -> Unit) {
    Column(Modifier.width(200.dp).fillMaxHeight().background(Color(0xFF0B0D12)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("kumahon", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 20.dp))
        for ((t, label) in listOf(Tab.Home to "Home", Tab.Library to "Library", Tab.Discover to "Discover", Tab.Releases to "Releases", Tab.Downloads to "Downloads", Tab.Review to "Review", Tab.Stats to "Stats", Tab.Dictionaries to "Dictionaries", Tab.Settings to "Settings").filter { (dictionaries || it.first != Tab.Dictionaries) && (downloads >= 0 || it.first != Tab.Downloads) && (releases >= 0 || it.first != Tab.Releases) && (discover || it.first != Tab.Discover) && (stats || it.first != Tab.Stats) }) {
            val on = t == tab
            Row(
                Modifier.fillMaxWidth().height(48.dp)
                    .then(if (on) Modifier.background(Color.White) else Modifier)
                    .clickable { pick(t) }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, color = if (on) Color.Black else Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                val n = if (t == Tab.Review) due else if (t == Tab.Downloads) downloads else if (t == Tab.Releases) releases else 0
                if (n > 0) Text("$n", color = if (on) Color.Black.copy(alpha = 0.6f) else K.secondary, fontSize = 14.sp)
            }
        }
    }
}


private val answerKeys = listOf(Key.One, Key.Two, Key.Three, Key.Four)

@Composable
fun ReviewScreen(m: ReviewModel) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier.fillMaxSize().focusRequester(focus).focusable().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when {
                m.confirmDelete -> { if (e.key == Key.Escape) m.confirmDelete = false; true }
                e.key == Key.Delete && m.card != null && !m.offline -> { m.confirmDelete = true; true }
                e.key == Key.Z && m.canUndo -> { m.undo(); true }
                e.key == Key.S && m.sentenceAudio != null -> { m.playSentence(); true }
                e.key == Key.W && m.shown -> { m.playWord(); true }
                e.key == Key.Spacebar && !m.shown -> { m.show(); true }
                m.shown && e.key in answerKeys -> { m.answer(answerKeys.indexOf(e.key) + 1); true }
                else -> false
            }
        }.padding(32.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Text("Review", fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
            val s = m.session
            if (s.queue.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("${s.newCount} new", color = K.blue, fontWeight = FontWeight.SemiBold)
                    Text("${s.againCount} again", color = K.red, fontWeight = FontWeight.SemiBold)
                    Text("${s.dueCount} due", color = K.green, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.weight(1f))
            m.note?.let { Text(it, Modifier.weight(1f, fill = false), color = K.secondary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
            if (m.card != null && !m.offline && m.sentenceAudio != null) Btn("Sentence   S") { m.playSentence() }
            if (m.card != null && !m.offline && m.shown) Btn("Word   W") { m.playWord() }
            if (m.canUndo && !m.offline) Btn("Undo   Z") { m.undo() }
            if (m.card != null && !m.offline) Btn("Delete   Del") { m.confirmDelete = true }
        }
        val card = m.card
        if (card == null || m.offline) {
            if (!m.loading) EmptyReview(m, Modifier.fillMaxWidth().weight(1f).padding(top = 24.dp)) else Box(Modifier.weight(1f))
        } else {
            Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                CardPanel(m, card.word, card.sentence, card.meaning)
            }
            if (!m.shown) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val shape = RectangleShape
                    Box(Modifier.width(420.dp).height(72.dp).clip(shape).background(Color.White).clickable { m.show() }, contentAlignment = Alignment.Center) {
                        Text("Show answer   Space", color = Color.Black, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)) {
                    for (r in 1..4) AnswerButton(m, r)
                }
            }
        }
    }
    m.card?.takeIf { m.confirmDelete }?.let { DeleteConfirm(m, it.word) }
    }
}

@Composable
private fun DeleteConfirm(m: ReviewModel, word: String) = Overlay({ m.confirmDelete = false }) {
    Column(Modifier.width(460.dp).background(K.panel).padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Delete this card?", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("${ReviewLogic.parseWord(word).spelling} leaves Review on all your devices. Its review history stays.", color = K.secondary)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Btn("Keep it") { m.confirmDelete = false }
            Btn("Delete card", primary = true) { m.delete() }
        }
    }
}

@Composable
private fun AnswerButton(m: ReviewModel, rating: Int) {
    val good = rating == 3
    val shape = RectangleShape
    Column(
        Modifier.width(180.dp).height(84.dp).clip(shape)
            .then(if (good) Modifier.background(Color.White) else Modifier.background(K.panel))
            .clickable { m.answer(rating) },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(m.intervals.getOrNull(rating - 1).orEmpty().ifEmpty { " " }, color = if (good) Color.Black else Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(
            "${listOf("Again", "Hard", "Good", "Easy")[rating - 1]}   $rating",
            color = when { good -> Color.Black.copy(alpha = 0.6f); rating == 1 -> K.red; else -> K.secondary },
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun CardPanel(m: ReviewModel, wordRaw: String, sentenceRaw: String, meaningRaw: String) {
    val word = remember(wordRaw) { ReviewLogic.parseWord(wordRaw) }
    val face = m.faces.firstOrNull() ?: Face("", ReviewLogic.cardSentence(sentenceRaw))
    val meaning = remember(meaningRaw) { ReviewLogic.plainText(meaningRaw) }
    val shape = RectangleShape
    Column(
        Modifier.widthIn(max = 960.dp).fillMaxWidth().fillMaxHeight().clip(shape).background(K.panel)
            .clickable(enabled = !m.shown) { m.show() }.padding(36.dp),
    ) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            if (face.where.isNotEmpty()) Text(face.where, color = K.secondary, fontSize = 15.sp, maxLines = 2)
            if (face.sentence.isBlank()) {
                Text(word.spelling, fontSize = 72.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            } else {
                Text(marked(face.sentence, word.spelling), fontSize = 34.sp, lineHeight = 50.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
            }
        }
        if (m.shown) {
            Box(Modifier.padding(vertical = 18.dp).fillMaxWidth().height(1.dp))
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                if (word.reading.isNotEmpty()) Text(word.reading, color = K.secondary, fontSize = 18.sp)
                if (face.sentence.isNotBlank()) Text(word.spelling, fontSize = 52.sp, fontWeight = FontWeight.Bold)
                if (meaning.isNotEmpty()) Text(meaning, fontSize = 20.sp, lineHeight = 30.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

private fun marked(text: String, word: String): AnnotatedString = buildAnnotatedString {
    for ((part, hit) in ReviewLogic.segments(text, word)) {
        if (hit) withStyle(SpanStyle(background = K.green.copy(alpha = 0.3f))) { append(part) } else append(part)
    }
}

@Composable
private fun EmptyReview(m: ReviewModel, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (m.offline) {
                Text(KumapieCards.OFFLINE, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                PillButton("Retry", primary = true) { m.retry() }
            } else {
                Text("No cards due.", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("Cards you mine on this PC appear here; reviews of the same word on the tablet count too.", color = K.secondary, fontSize = 17.sp, lineHeight = 26.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}


@Composable
fun SettingsScreen(sync: PeerSync, syncNow: suspend () -> Boolean, hd: HdMode? = null, outline: FileFlag? = null, lib: LibraryModel? = null, choice: SyncChoice? = null) {
    val scope = rememberCoroutineScope()
    fun line() = when {
        choice?.value == SyncChoice.NONE -> "Sync is off. Press Sync now to turn it on."
        sync.paired() -> sync.status().replace("Paired with", "Synced with")
        else -> "Not synced yet. Open kumapie on this PC, then press Sync now."
    }
    var status by remember { mutableStateOf(line()) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(sync) { while (true) { kotlinx.coroutines.delay(5_000); if (!busy) status = line() } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text("Settings", fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
        val shape = RectangleShape
        Column(Modifier.widthIn(max = 820.dp).fillMaxWidth().clip(shape).background(K.panel).padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Sync", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("kumapie on this PC picks the hub; kumahon follows it.", color = K.secondary, fontSize = 16.sp, lineHeight = 24.sp)
            Text(if (busy) "Syncing..." else status, fontSize = 16.sp, lineHeight = 24.sp)
            PillButton("Sync now", primary = true, enabled = !busy) {
                busy = true
                choice?.set(SyncChoice.KUMAPIE)
                scope.launch { try { syncNow() } finally { busy = false; status = line() } }
            }
        }
        if (lib != null) AniListSettings(lib, Modifier.widthIn(max = 820.dp).fillMaxWidth().clip(shape).background(K.panel).padding(28.dp))
        if (outline != null) Row(Modifier.widthIn(max = 820.dp).fillMaxWidth().clip(shape).background(K.panel).padding(28.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Outline boxes by word colour", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("Only boxes with a coloured word: red, then green, then blue. Needs kumapie open on this PC.", color = K.secondary, fontSize = 15.sp, lineHeight = 22.sp)
            }
            PillButton(if (outline.on) "On" else "Off", primary = outline.on) { outline.set(!outline.on) }
        }
        if (hd != null) Column(Modifier.widthIn(max = 820.dp).fillMaxWidth().clip(shape).background(K.panel).padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Hachidori", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Hachidori popup", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text("In the reader, Hachidori's popup replaces kumahon's. It uses kumapie's dictionaries.", color = K.secondary, fontSize = 15.sp, lineHeight = 22.sp)
                }
                PillButton(if (hd.on) "On" else "Off", primary = hd.on, enabled = !hd.busy) { scope.launch(Dispatchers.IO) { hd.set(!hd.on) } }
            }
            if (hd.on && !hd.busy) PillButton("Open Hachidori settings") { hd.openSettings() }
            if (hd.busy) Text("Starting Hachidori… The first start downloads about 150 MB.", color = K.secondary, fontSize = 15.sp)
            hd.problem?.let { Text(it, color = K.ice, fontSize = 15.sp, lineHeight = 22.sp) }
        }
    }
}

@Composable
private fun SyncPage(choice: SyncChoice, kumapieHere: () -> Boolean, firstSync: () -> Boolean) {
    val scope = rememberCoroutineScope()
    var here by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf(SyncChoice.NONE) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        here = withContext(Dispatchers.IO) { kumapieHere() }
        if (here && !touched) pick = SyncChoice.KUMAPIE
    }
    Column(Modifier.fillMaxSize().background(K.page).verticalScroll(rememberScrollState()).padding(48.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Sync this device", fontSize = 40.sp, fontWeight = FontWeight.SemiBold)
        Text("Sync first: your AniList, Real-Debrid, settings and known words come over from your other devices.", color = K.secondary, fontSize = 17.sp, lineHeight = 26.sp, modifier = Modifier.widthIn(max = 620.dp))
        Column(Modifier.widthIn(max = 620.dp).padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SyncOption("Sync through kumapie", if (here) "kumapie is on this PC: kumahon uses its sync." else "Open kumapie desktop on this PC, then choose this.", pick == SyncChoice.KUMAPIE, true) { pick = SyncChoice.KUMAPIE; touched = true; note = null }
            SyncOption("Pair with another device", if (here) "Pair in kumapie desktop: kumahon follows it." else "Install kumapie desktop on this PC first.", false, false) {}
            SyncOption("Don't sync", "Keep everything on this PC. You can turn sync on later in Settings.", pick == SyncChoice.NONE, true) { pick = SyncChoice.NONE; touched = true; note = null }
        }
        note?.let { Text(it, color = K.ice, fontSize = 15.sp, lineHeight = 22.sp) }
        PillButton(if (busy) "Syncing..." else "Continue", primary = true, enabled = !busy) {
            if (pick == SyncChoice.NONE) return@PillButton choice.set(SyncChoice.NONE)
            busy = true
            scope.launch {
                val ok = withContext(Dispatchers.IO) { runCatching { firstSync() }.getOrDefault(false) }
                busy = false
                if (ok) choice.set(SyncChoice.KUMAPIE) else note = "kumapie didn't answer. Open kumapie desktop on this PC and try again."
            }
        }
    }
}

@Composable
private fun SyncOption(title: String, sub: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val shape = RectangleShape
    Row(
        Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.5f).clip(shape)
            .background(if (selected) Color.White.copy(alpha = 0.08f) else K.panel)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.padding(top = 2.dp).height(20.dp).width(20.dp).clip(RectangleShape).border(2.dp, if (selected) Color.White else K.secondary, RectangleShape), contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.height(10.dp).width(10.dp).clip(RectangleShape).background(Color.White))
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(sub, color = K.secondary, fontSize = 15.sp, lineHeight = 22.sp)
        }
    }
}

@Composable
fun PillButton(label: String, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RectangleShape
    Box(
        Modifier.height(44.dp).alpha(if (enabled) 1f else 0.4f).clip(shape)
            .then(if (primary) Modifier.background(Color.White) else Modifier.background(K.panel))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (primary) Color.Black else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}
