package eu.kanade.tachiyomi.ui.glass.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.Navigator
import coil3.compose.AsyncImage
import eu.kanade.presentation.glass.CoverCard
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassIcon
import eu.kanade.presentation.glass.Meter
import eu.kanade.presentation.glass.Pill
import eu.kanade.tachiyomi.data.download.LocalSeriesSync
import eu.kanade.tachiyomi.ui.glass.GlassTitle
import eu.kanade.tachiyomi.ui.glass.GlassTitles
import eu.kanade.tachiyomi.ui.glass.GlassTitlesModel
import eu.kanade.tachiyomi.ui.glass.Hero
import eu.kanade.tachiyomi.ui.glass.openTitle
import eu.kanade.tachiyomi.ui.glass.statusLabel
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.glass.discover.NeedsList
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.reader.glass.paceAt
import eu.kanade.presentation.reader.glass.rememberPaceNow
import eu.kanade.tachiyomi.data.pace.Pace
import chimahon.anilist.PaceLogic
import eu.kanade.tachiyomi.ui.glass.HomeSort
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

/** Canvas `Main.dc.html` without the language pills and known meters. */
@Composable
fun GlassHomePage(model: GlassTitlesModel, navigator: Navigator, historyModel: eu.kanade.tachiyomi.ui.history.HistoryScreenModel) {
    val titles by model.titles.collectAsStateWithLifecycle()
    val list = titles ?: return
    // each row's order, kept across opens (Pedro, 2026-12-02)
    val prefs = remember { Injekt.get<UiPreferences>() }
    val readingSortPref = remember { prefs.glassHomeReadingSort() }
    val planningSortPref = remember { prefs.glassHomePlanningSort() }
    val readingSort = HomeSort.of(readingSortPref.collectAsState().value, HomeSort.RECENT)
    val planningSort = HomeSort.of(planningSortPref.collectAsState().value, HomeSort.ADDED)
    val pace by eu.kanade.tachiyomi.data.sync.HomeShare.pace.collectAsStateWithLifecycle(remember { eu.kanade.tachiyomi.data.sync.HomeShare.current() })
    val now = rememberPaceNow()
    val held = remember(pace, now) { pace.filterValues { it.locked(now) }.keys }
    val reading = remember(list, readingSort, held) {
        GlassTitles.reading(list, readingSort) { t -> t.mediaId in held }
    }
    val planning = remember(list, planningSort) { GlassTitles.planning(list, planningSort) }
    val hero = remember(list, held, planning) { GlassTitles.hero(list, held, planning) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().height(470.dp)) {
            hero?.let { Backdrop(it.title) }
            Header(model, navigator)
            if (list.isEmpty()) {
                Box(Modifier.padding(start = 108.dp, top = 160.dp, end = 32.dp)) {
                    NeedsList(stringResource(MR.strings.glass_empty))
                }
            } else {
                hero?.let { HeroText(it, navigator) }
            }
        }
        Spacer(Modifier.height(10.dp))
        Shelf(stringResource(MR.strings.glass_row_reading), reading, navigator, HomeSort.READING, readingSort, { readingSortPref.set(it.key) }, historyModel, list)
        Spacer(Modifier.height(24.dp))
        Shelf(stringResource(MR.strings.glass_row_planning), planning, navigator, HomeSort.PLANNING, planningSort, { planningSortPref.set(it.key) })
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun Header(model: GlassTitlesModel, navigator: Navigator) {
    Row(
        Modifier.padding(start = 108.dp, top = 28.dp, end = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Refresh (Settings > AniList "Sync now") and Classic view (Settings > Advanced) left Home (Pedro, 2026-12-02)
        if (model.refreshing) {
            Text(stringResource(MR.strings.glass_refreshing), color = Glass.secondary, fontSize = Glass.body)
        }
        // chimahon: a fresh install over an existing folder links its series one by one, paced for AniList
        val adopting by LocalSeriesSync.adopting.collectAsStateWithLifecycle()
        adopting?.let { (done, of) ->
            Text(stringResource(MR.strings.glass_adopting, done, of), color = Glass.secondary, fontSize = Glass.body)
        }
        // chimahon: a failed refresh is in the Needs attention panel (rail), not here
    }
}

/** Banner (or the cover blurred and dimmed when AniList has none) on the right 3/4, gradients, the big cover. */
@Composable
private fun BoxScope.Backdrop(t: GlassTitle) {
    val shape = RectangleShape
    val cover = t.entry.coverLarge ?: t.entry.cover
    Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(0.75f).fillMaxHeight().background(Glass.panel)) {
        val banner = t.entry.banner
        AsyncImage(
            model = banner ?: cover,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .then(if (banner == null) Modifier.blur(24.dp).alpha(0.5f) else Modifier),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to Glass.page,
                    0.4f to Glass.page.copy(alpha = 0.78f),
                    0.8f to Glass.page.copy(alpha = 0.1f),
                    1f to Glass.page.copy(alpha = 0.1f),
                ),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.6f to Glass.page.copy(alpha = 0f), 1f to Glass.page),
            ),
        )
        AsyncImage(
            model = cover,
            contentDescription = t.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 80.dp, top = 56.dp)
                .size(220.dp, 330.dp)
                .clip(shape)
                .border(1.dp, Glass.line, shape),
        )
    }
}

@Composable
private fun HeroText(hero: Hero, navigator: Navigator) {
    val context = LocalContext.current
    val t = hero.title
    val next = t.next
    Column(
        // end 340: clear of the 220dp cover at 80dp from the right
        Modifier.padding(start = 108.dp, top = 160.dp, end = 340.dp).widthIn(max = 560.dp),
    ) {
        Text(
            t.name,
            fontSize = Glass.hero,
            lineHeight = 48.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(heroLine(hero), color = Glass.secondary, fontSize = Glass.label, modifier = Modifier.padding(top = 8.dp))
        t.readFraction?.let { Meter(it, Modifier.padding(top = 14.dp).width(380.dp), color = Glass.ice) }
        Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val chapter = t.chapter
            if (hero.resume && (chapter != null || next != null)) {
                Pill(
                    stringResource(MR.strings.glass_resume),
                    onClick = {
                        context.startActivity(
                            if (chapter != null) {
                                ReaderActivity.newIntent(context, chapter.mangaId, chapter.chapterId)
                            } else {
                                ReaderActivity.newIntent(context, t.localMangaId, next!!.chapterId)
                            },
                        )
                    },
                    primary = true,
                    icon = "play",
                )
            }
            Pill(stringResource(if (t.chapterMode) MR.strings.glass_chapters_tab_chapters else MR.strings.glass_volumes), onClick = { openTitle(navigator, t) }, primary = !hero.resume)
        }
    }
}

/** "Vol. 3 · page 41 · 2 of 18 volumes read" for a title to resume; else its volume count or list status. */
@Composable
internal fun heroLine(hero: Hero): String {
    val t = hero.title
    val next = t.next
    val total = t.total
    val chapter = t.chapter
    val where = when {
        hero.resume && chapter != null -> stringResource(MR.strings.glass_chapters_resume, chapter.number, chapter.page)
        hero.resume && next != null && next.lastPageRead > 0 ->
            stringResource(MR.strings.glass_hero_vol_page, GlassTitles.volumeLabel(next), next.lastPageRead + 1)
        hero.resume && next != null -> stringResource(MR.strings.glass_hero_vol, GlassTitles.volumeLabel(next))
        total != null -> stringResource(MR.strings.glass_n_volumes, total)
        else -> statusLabel(t.entry.status)
    }
    // the bar below is volume progress, not page progress: the resume line says so
    val read = if (hero.resume && chapter == null && next != null && total != null) {
        " · " + stringResource(MR.strings.glass_hero_volumes_read, t.volumesRead.coerceAtMost(total), total)
    } else {
        ""
    }
    return where + read
}

@Composable
private fun Shelf(
    name: String,
    titles: List<GlassTitle>,
    navigator: Navigator,
    sorts: List<HomeSort>,
    sort: HomeSort,
    onSort: (HomeSort) -> Unit,
    historyModel: eu.kanade.tachiyomi.ui.history.HistoryScreenModel? = null,
    all: List<GlassTitle> = emptyList(),
) {
    if (titles.isEmpty()) return
    // the Reading shelf can flip to the full history list (Covers | History)
    var history by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    Column(Modifier.padding(start = 108.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(end = 32.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, fontSize = Glass.label, fontWeight = FontWeight.SemiBold)
            Text(titles.size.toString(), color = Glass.secondary, fontSize = Glass.body)
            if (historyModel != null) {
                Spacer(Modifier.weight(1f))
                CoversHistorySwitch(history) { history = it }
            }
        }
        if (history && historyModel != null) {
            GlassHistoryList(historyModel, all, navigator, Modifier.padding(end = 32.dp))
            return@Column
        }
        SortTabs(sorts, sort, onSort, Modifier.padding(top = 0.dp))
        val pace by eu.kanade.tachiyomi.data.sync.HomeShare.pace.collectAsStateWithLifecycle(Pace.all.value)
        val now = rememberPaceNow()
        val locked = { t: GlassTitle -> pace[t.mediaId]?.locked(now) == true }
        val catchUp = sort == HomeSort.CATCH_UP
        val firstWaiting = if (catchUp) titles.firstOrNull { !locked(it) && GlassTitles.waitingFor(it) != null }?.mediaId else null
        val firstLocked = if (catchUp) titles.firstOrNull(locked)?.mediaId else null
        val labels = mapOf(firstWaiting to MR.strings.glass_home_waiting_label, firstLocked to MR.strings.glass_home_locked_label) - null
        LazyRow(
            // a new order starts at its first cover (a kept state would follow the old first one by key)
            state = androidx.compose.runtime.key(sort) { androidx.compose.foundation.lazy.rememberLazyListState() },
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            contentPadding = PaddingValues(end = 32.dp, top = if (labels.isNotEmpty()) 18.dp else 0.dp),
        ) {
            items(titles, key = { it.mediaId }) { t ->
                val hint = sortHint(t, sort)
                val label = labels[t.mediaId]
                Row {
                if (label != null && t.mediaId != titles.first().mediaId) {
                    Box(Modifier.width(1.dp).height(165.dp).background(Glass.line))
                    Spacer(Modifier.width(24.dp))
                }
                Box {
                if (label != null) Text(
                    stringResource(label).uppercase(), color = Glass.secondary, fontSize = 11.sp, letterSpacing = 1.sp,
                    maxLines = 1, softWrap = false, modifier = Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).offset(y = (-18).dp),
                )
                CoverCard(
                    cover = t.entry.cover,
                    title = t.name,
                    onClick = { openTitle(navigator, t) },
                    modifier = Modifier.width(110.dp),
                    progress = t.readFraction,
                    meter = when {
                        isPaused(t) -> ({ ReadCaption(t) })
                        hint != null -> ({ Text(hint, color = Glass.secondary, fontSize = Glass.caption, maxLines = 1) })
                        historyModel != null -> ({ ReadCaption(t) })
                        else -> null
                    },
                )
                }
                }
            }
        }
    }
}

@Composable
internal fun isPaused(t: GlassTitle): Boolean {
    val pace by eu.kanade.tachiyomi.data.sync.HomeShare.pace.collectAsStateWithLifecycle(Pace.all.value)
    return pace[t.mediaId]?.locked(rememberPaceNow()) == true
}

@Composable
internal fun ReadCaption(t: GlassTitle) {
    val pace by eu.kanade.tachiyomi.data.sync.HomeShare.pace.collectAsStateWithLifecycle(Pace.all.value)
    val s = pace[t.mediaId]
    if (s != null && s.locked(rememberPaceNow())) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            GlassIcon("lock", size = 14.dp, tint = Glass.ice)
            Text(PaceLogic.short(paceAt(s.expiry)), color = Glass.ice, fontSize = Glass.caption, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        return
    }
    val news by eu.kanade.tachiyomi.ui.glass.title.ChapterNews.marks.collectAsStateWithLifecycle()
    if (t.mediaId in news) {
        Text(
            stringResource(MR.strings.glass_chapters_new),
            color = Glass.ice,
            fontSize = Glass.caption,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        return
    }
    val text = when {
        GlassTitles.isCaughtUp(t) -> stringResource(MR.strings.glass_hist_caught_up)
        t.lastRead != null -> readTime(t.lastRead!!)
        else -> return
    }
    Text(text, color = Glass.secondary, fontSize = Glass.caption, maxLines = 1)
}
