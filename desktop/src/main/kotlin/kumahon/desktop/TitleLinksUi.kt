package kumahon.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chimahon.anilist.AniListLibraryEntry
import eu.kanade.tachiyomi.ui.glass.discover.LinkKind
import eu.kanade.tachiyomi.ui.glass.discover.LinkedTitle
import eu.kanade.tachiyomi.ui.glass.discover.StaffPerson
import eu.kanade.tachiyomi.ui.glass.discover.StaffWorks
import eu.kanade.tachiyomi.ui.glass.discover.TitleLinks
import eu.kanade.tachiyomi.ui.glass.discover.TitleLinksParse
import eu.kanade.tachiyomi.ui.glass.discover.TitleLinksText
import kotlinx.coroutines.launch
import java.io.File

class LinkOpener(val manga: (AniListLibraryEntry) -> Unit, val staff: (StaffPerson, Boolean) -> Unit) {
    fun open(t: LinkedTitle) {
        when (t.kind) {
            LinkKind.MANGA -> manga(t.entry)
            LinkKind.NOVEL -> browse(TitleLinksParse.aniListUrl(t.kind, t.entry.mediaId))
            LinkKind.ANIME -> if (!Kumapie.open(t.entry.mediaId)) browse(TitleLinksParse.aniListUrl(t.kind, t.entry.mediaId))
        }
    }

    private fun browse(url: String) {
        runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }.onFailure { System.err.println("browse: $it") }
    }
}

object Kumapie {
    private const val KEY = "HKCU\\Software\\Classes\\kumapie\\shell\\open\\command"

    fun exeOf(command: String): File? {
        val path = if (command.startsWith("\"")) command.drop(1).substringBefore('"') else command.substringBefore(' ')
        return File(path).takeIf { path.isNotBlank() && it.isFile }
    }

    fun parseRegQuery(out: String): String? =
        out.lineSequence().map { it.trim() }.firstOrNull { it.contains("REG_SZ") }?.substringAfter("REG_SZ")?.trim()?.ifEmpty { null }

    fun open(animeId: Long): Boolean = try {
        val p = ProcessBuilder("reg", "query", KEY, "/ve").redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        val exe = parseRegQuery(out)?.let(::exeOf)
        if (exe == null) false else {
            ProcessBuilder(exe.path, TitleLinksParse.kumapieLink(animeId)).start()
            true
        }
    } catch (e: Exception) {
        System.err.println("kumapie: $e")
        false
    }
}

@Composable
fun TitleLinksSection(mediaId: Long, m: DiscoverModel, covers: CoverCache?, opener: LinkOpener) {
    var links by remember(mediaId) { mutableStateOf(m.cachedLinks(mediaId)) }
    var asking by remember(mediaId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(mediaId) { m.links(mediaId)?.let { links = it } }
    val l = links ?: return
    if (l.isEmpty) return
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
        if (l.relations.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Caps("Relations")
            ShownRow(l.relations, false, {}, { it.entry.mediaId }, 150.dp) { t ->
                LinkCover(t, covers, Modifier.width(150.dp), TitleLinksText.line(t)) { opener.open(t) }
            }
        }
        if (l.staff.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Caps("Staff")
            ShownRow(l.staff, l.moreStaff, {
                if (!asking) {
                    asking = true
                    scope.launch { m.moreStaff(mediaId, l)?.let { links = it }; asking = false }
                }
            }, { it.id }, 148.dp) { p ->
                Portrait(p, covers) { opener.staff(p, l.adultAllowed) }
            }
        }
    }
}

@Composable
private fun <T> ShownRow(all: List<T>, more: Boolean, onMore: () -> Unit, key: (T) -> Any, tileWidth: Dp, tile: @Composable (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val shown = if (open) all else all.take(TitleLinksParse.FIRST_SHOWN)
    val state = rememberLazyListState()
    if (open && more) LaunchedEffect(state, all.size) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.collect { if (it >= all.size - 4) onMore() }
    }
    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(end = 16.dp)) {
        items(shown, key = key) { tile(it) }
        if (!open && (all.size > TitleLinksParse.FIRST_SHOWN || more)) item(key = "all") {
            Box(Modifier.width(tileWidth).padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                Btn("Show all (${TitleLinksText.count(all.size, more)})") { open = true; if (more) onMore() }
            }
        }
    }
}

@Composable
private fun LinkCover(t: LinkedTitle, covers: CoverCache?, modifier: Modifier, line: String, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Cover(covers, t.entry.coverLarge ?: t.entry.cover, Modifier.fillMaxWidth().aspectRatio(0.7f))
        Text(t.entry.native ?: t.entry.romaji ?: t.entry.english.orEmpty(), fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(line, color = Look.quiet, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Portrait(p: StaffPerson, covers: CoverCache?, onClick: () -> Unit) {
    Column(Modifier.width(148.dp).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Cover(covers, p.image, Modifier.size(124.dp).clip(CircleShape))
        Text(p.name, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Text(p.roles.joinToString(", "), color = Look.quiet, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
fun StaffWorksScreen(p: StaffPerson, adultAllowed: Boolean, m: DiscoverModel, covers: CoverCache?, opener: LinkOpener, back: () -> Unit) {
    var works by remember(p.id) { mutableStateOf(StaffWorks(name = p.name, image = p.image)) }
    var failed by remember(p.id) { mutableStateOf(false) }
    var asking by remember(p.id) { mutableStateOf(false) }
    val state = rememberLazyGridState()
    val count = works.manga.size + works.anime.size
    LaunchedEffect(p.id, count, works.nextType, asking) {
        if (asking || failed || works.nextType == null) return@LaunchedEffect
        val last = snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
        last.collect { i ->
            if (i >= count - 6 && !asking && works.nextType != null) {
                asking = true
                val next = m.works(p.id, works, adultAllowed)
                if (next != null) works = next else failed = true
                asking = false
            }
        }
    }
    ProvideTextStyle(Look.base) {
        LazyVerticalGrid(
            GridCells.Adaptive(150.dp),
            Modifier.fillMaxSize().background(Look.page).padding(horizontal = 32.dp),
            state,
            contentPadding = PaddingValues(top = 24.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(Modifier.clickable(onClick = back).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Ic("chevLeft", Look.quiet, 18)
                        Text("Back", color = Look.quiet)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        Cover(covers, works.image, Modifier.size(96.dp).clip(CircleShape))
                        Text(works.name, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    }
                    if (failed && count == 0) Text("AniList did not answer", color = Look.quiet)
                }
            }
            listOf("Manga" to works.manga, "Anime" to works.anime).forEach { (heading, list) ->
                if (list.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) { Caps("$heading · ${list.size}", Modifier.padding(top = 12.dp)) }
                    items(list, key = { "$heading-${it.entry.mediaId}" }) { t ->
                        LinkCover(t, covers, Modifier, TitleLinksText.line(t, relation = false)) { opener.open(t) }
                    }
                }
            }
        }
    }
}
