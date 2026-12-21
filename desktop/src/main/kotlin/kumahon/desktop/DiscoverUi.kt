package kumahon.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chimahon.anilist.AniListLibraryEntry
import chimahon.anilist.Length
import eu.kanade.tachiyomi.ui.glass.discover.BrowseFilters
import eu.kanade.tachiyomi.ui.glass.discover.BrowseState
import eu.kanade.tachiyomi.ui.glass.discover.MangaDetails
import eu.kanade.tachiyomi.ui.glass.discover.MyList
import eu.kanade.tachiyomi.ui.glass.discover.NextVolumeRanking
import eu.kanade.tachiyomi.ui.glass.discover.Pick
import eu.kanade.tachiyomi.ui.glass.discover.Reason
import kumahub.anilist.AniListGenres

enum class DiscoverTab(val label: String) { PICK("Pick for me"), DUEL("This or that"), BROWSE("Browse") }

fun reasonLine(r: Reason): String = when (r) {
    is Reason.Recommended -> "AniList readers of ${r.by} recommend it"
    is Reason.Taste -> if (r.titles.isEmpty()) "You tend to like ${r.features.joinToString(", ")}" else "${r.features.joinToString(", ")}: like ${r.titles.joinToString(", ")}, which you completed"
    is Reason.Finished -> "Finished at ${r.volumes} volumes: no waiting for the next one"
    is Reason.Score -> "AniList readers score it ${r.averageScore}%"
}

fun browseCount(b: BrowseState) = if (b.hasNext) "${b.entries.size}+ titles" else "${b.entries.size} titles"

fun tagHints(b: BrowseState, f: BrowseFilters): List<String> =
    (f.tagsIn + f.tagsOut + b.entries.flatMap { e -> e.tags.filter { !it.spoiler && it.rank >= 60 }.map { it.name } }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key })
        .distinct().take(24)

private fun Length.label() = when (this) {
    Length.SHORT -> "1–5 vols"
    Length.MEDIUM -> "6–15"
    Length.LONG -> "16–30"
    Length.VERY_LONG -> "31+"
}

private fun title(e: AniListLibraryEntry) = e.native ?: e.romaji ?: e.english ?: ""

@Composable
fun DiscoverScreen(m: DiscoverModel, lib: LibraryModel, covers: CoverCache?, open: (AniListLibraryEntry) -> Unit) {
    var tab by remember { mutableStateOf(DiscoverTab.PICK) }
    LaunchedEffect(lib.entries.size, lib.token) { m.loadRecs(); m.ensurePick() }
    ProvideTextStyle(Look.base) {
        Column(Modifier.fillMaxSize().background(Look.page)) {
            Row(Modifier.padding(start = 32.dp, top = 24.dp, end = 32.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Discover", fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 24.dp))
                DiscoverTab.entries.forEach { t -> Opt(t.label, tab == t) { tab = t; if (t == DiscoverTab.DUEL && m.duel == null) m.startDuel() } }
            }
            m.note?.let { Text(it, Modifier.padding(horizontal = 32.dp, vertical = 4.dp), color = Look.accent, fontSize = 13.sp) }
            m.error?.let { Text("AniList: $it", Modifier.padding(horizontal = 32.dp, vertical = 4.dp), color = Look.accent, fontSize = 13.sp) }
            if (!m.loggedIn) Text("Log in to AniList to get picks from your list and browse AniList.", Modifier.padding(32.dp), color = Look.quiet)
            else when (tab) {
                DiscoverTab.PICK -> PickTab(m, covers, open)
                DiscoverTab.DUEL -> DuelTab(m, covers, open)
                DiscoverTab.BROWSE -> BrowseTab(m, covers, open)
            }
        }
    }
}

@Composable
private fun AddButton(m: DiscoverModel, e: AniListLibraryEntry) {
    val status = m.statusOf(e.mediaId).ifEmpty { e.status }
    when {
        status == "PLANNING" -> Btn("On Plan to read", enabled = false) {}
        status.isNotEmpty() -> Unit
        else -> Btn(if (e.mediaId in m.adding) "Adding…" else "Add to Plan to read", primary = true, enabled = e.mediaId !in m.adding) { m.addPlanning(e) }
    }
}

@Composable
private fun PickTab(m: DiscoverModel, covers: CoverCache?, open: (AniListLibraryEntry) -> Unit) {
    val p = m.pick()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (p == null) {
            Text("Nothing to pick: no Plan to read, Reading or Paused title is left", color = Look.quiet)
            return@Column
        }
        Row(Modifier.fillMaxWidth().background(Look.raised).padding(24.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Cover(covers, p.entry.coverLarge ?: p.entry.cover, Modifier.size(200.dp, 290.dp).clickable { open(p.entry) })
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title(p.entry), fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull("${p.match}% match", p.entry.volumes?.takeIf { it > 0 }?.let { "$it vols" }, p.entry.year?.toString()).joinToString(" · "), color = Look.quiet)
                Caps("Why this one")
                m.reasons(p).forEach { Text(reasonLine(it), fontSize = 15.sp) }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AddButton(m, p.entry)
                    Btn("Open") { open(p.entry) }
                    Btn("Another") { m.next() }
                }
            }
        }
    }
}

@Composable
private fun DuelTab(m: DiscoverModel, covers: CoverCache?, open: (AniListLibraryEntry) -> Unit) {
    val d = m.duel
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (d == null || d.all.size < 2) {
            Text("Not enough titles for a knockout", color = Look.quiet)
            return@Column
        }
        val winner = d.winner
        val pair = d.pair
        if (winner != null) {
            Text("You chose", color = Look.quiet)
            Row(Modifier.fillMaxWidth().background(Look.raised).padding(24.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                Cover(covers, winner.entry.coverLarge ?: winner.entry.cover, Modifier.size(200.dp, 290.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(title(winner.entry), fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AddButton(m, winner.entry)
                        Btn("Open") { open(winner.entry) }
                        Btn("Again") { m.startDuel() }
                    }
                }
            }
        } else if (pair != null) {
            Text("Match ${d.done + 1} of ${d.total} · ${d.all.size} titles", color = Look.quiet)
            Text("Which one tonight?", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                listOf(pair.first to true, pair.second to false).forEach { (p, first) ->
                    Column(Modifier.weight(1f).background(Look.raised).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Cover(covers, p.entry.coverLarge ?: p.entry.cover, Modifier.fillMaxWidth().height(380.dp).clickable { m.choose(first) })
                        Text(title(p.entry), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Btn("Keep this one", primary = true) { m.choose(first) }
                            Btn("Open") { open(p.entry) }
                        }
                    }
                }
            }
            Text("The one you keep stays, the other is out.", color = Look.quiet, fontSize = 13.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BrowseTab(m: DiscoverModel, covers: CoverCache?, open: (AniListLibraryEntry) -> Unit) {
    LaunchedEffect(Unit) { m.startBrowse() }
    val f = m.filters
    val b = m.browse
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(260.dp).fillMaxHeight().background(Look.panel).verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Group("Genres") {
                FlowRow { AniListGenres.ALL.forEach { g -> Opt(g, g in f.genres) { m.changeFilters(f.copy(genres = if (g in f.genres) f.genres - g else f.genres + g)) } } }
            }
            Group("Status") {
                Opt("Finished", f.status == "FINISHED") { m.changeFilters(f.copy(status = if (f.status == "FINISHED") null else "FINISHED")) }
                Opt("Releasing", f.status == "RELEASING") { m.changeFilters(f.copy(status = if (f.status == "RELEASING") null else "RELEASING")) }
            }
            Group("Length") { Length.entries.forEach { l -> Opt(l.label(), f.length == l) { m.changeFilters(f.copy(length = if (f.length == l) null else l)) } } }
            Group("My list") {
                Opt("Hide my list", f.myList == MyList.HIDE) { m.changeFilters(f.copy(myList = if (f.myList == MyList.HIDE) null else MyList.HIDE)) }
                Opt("Only Planning", f.myList == MyList.ONLY_PLANNING) { m.changeFilters(f.copy(myList = if (f.myList == MyList.ONLY_PLANNING) null else MyList.ONLY_PLANNING)) }
            }
            Group("Tags · AniList") {
                Text("Tags AniList ranks 60 or higher. Tap a tag to include it, tap again to leave it out.", color = Look.quiet, fontSize = 12.sp)
                FlowRow {
                    tagHints(b, f).forEach { t ->
                        Opt(if (t in f.tagsOut) "without $t" else t, t in f.tagsIn || t in f.tagsOut) { m.changeFilters(f.cycleTag(t)) }
                    }
                }
            }
            if (!f.isEmpty) Opt("Clear filters", false) { m.changeFilters(BrowseFilters()) }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Field(f.search, "Search AniList", Modifier.weight(1f)) { m.changeFilters(f.copy(search = it)) }
                Text(if (b.loading && b.entries.isEmpty()) "Loading…" else browseCount(b), color = Look.quiet)
            }
            if (!b.loading && b.entries.isEmpty() && b.page > 0) Text("Nothing matches these filters", color = Look.quiet)
            val state = rememberLazyGridState()
            NearEnd(state, b.entries.size) { m.loadMore() }
            LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.weight(1f), state, contentPadding = PaddingValues(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                items(b.entries, key = { it.mediaId }) { e ->
                    Column(Modifier.clickable { open(e) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Cover(covers, e.cover, Modifier.fillMaxWidth().height(215.dp))
                        Text(title(e), maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        val status = m.statusOf(e.mediaId).ifEmpty { e.status }
                        Text(listOfNotNull(e.volumes?.takeIf { it > 0 }?.let { "$it vols" }, if (status == "PLANNING") "Plan to read" else if (status.isNotEmpty()) "On your list" else null).joinToString(" · "), color = Look.quiet, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun NearEnd(state: LazyGridState, count: Int, more: () -> Unit) {
    LaunchedEffect(state, count) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.collect { if (it >= count - 12 && count > 0) more() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OutsideTitleScreen(first: AniListLibraryEntry, m: DiscoverModel, covers: CoverCache?, opener: LinkOpener? = null, back: () -> Unit) {
    var details by remember(first.mediaId) { mutableStateOf<MangaDetails?>(null) }
    LaunchedEffect(first.mediaId) { details = m.details(first.mediaId) }
    val e = details?.entry ?: first
    val description = details?.description
    ProvideTextStyle(Look.base) {
        Column(Modifier.fillMaxSize().background(Look.page).verticalScroll(rememberScrollState()).padding(32.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Row(Modifier.clickable(onClick = back).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Ic("chevLeft", Look.quiet, 18)
                Text("Back", color = Look.quiet)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                Cover(covers, e.coverLarge ?: e.cover, Modifier.size(200.dp, 290.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(title(e), fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(pretty(e.format), pretty(e.mediaStatus), e.volumes?.takeIf { it > 0 }?.let { plural(it, "volume") }, e.year?.toString(), e.averageScore?.let { "AniList $it%" }).joinToString(" · "), color = Look.quiet)
                    if (e.genres.isNotEmpty()) Text(e.genres.joinToString(", "))
                    val tags = e.tags.filter { !it.spoiler && it.rank >= 60 }.map { it.name }.take(12)
                    if (tags.isNotEmpty()) Text(tags.joinToString(", "), color = Look.quiet, fontSize = 13.sp)
                    Row(Modifier.padding(top = 8.dp)) { AddButton(m, e) }
                    m.note?.let { Text(it, color = Look.accent, fontSize = 13.sp) }
                    description?.let { Text(it, fontSize = 15.sp, lineHeight = 22.sp) }
                }
            }
            opener?.let { TitleLinksSection(e.mediaId, m, covers, it) }
        }
    }
}
