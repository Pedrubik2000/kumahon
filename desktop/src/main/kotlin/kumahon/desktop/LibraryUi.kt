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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chimahon.anilist.Length
import chimahon.anilist.SeriesLinker
import kotlinx.coroutines.launch

private fun Length.label() = when (this) {
    Length.SHORT -> "1–5 vols"
    Length.MEDIUM -> "6–15"
    Length.LONG -> "16–30"
    Length.VERY_LONG -> "31+"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(lib: LibraryModel, covers: CoverCache?, openTitle: (PcTitle) -> Unit) {
    val all = lib.titles()
    var f by remember { mutableStateOf(Filters()) }
    var linking by remember { mutableStateOf<Series?>(null) }
    val shown = Titles.library(all, f)
    val genres = remember(lib.entries) { Titles.genres(all) }
    ProvideTextStyle(Look.base) {
        Row(Modifier.fillMaxSize().background(Look.page)) {
            Column(Modifier.width(260.dp).fillMaxHeight().background(Look.panel).verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Group("List") {
                    Shelf.entries.forEach { s -> Opt(s.label, f.status == s) { f = Filters(s, f.pc, f.genres, f.length, f.query) } }
                }
                Group("On this PC") { Opt("On this PC", f.pc) { f = Filters(f.status, !f.pc, f.genres, f.length, f.query) } }
                if (genres.isNotEmpty()) Group("Genres") {
                    FlowRow { genres.take(24).forEach { g -> Opt(g, g in f.genres) { f = Filters(f.status, f.pc, if (g in f.genres) f.genres - g else f.genres + g, f.length, f.query) } } }
                }
                Group("Length") { Length.entries.forEach { l -> Opt(l.label(), f.length == l) { f = Filters(f.status, f.pc, f.genres, if (f.length == l) null else l, f.query) } } }
                Opt("Clear", false) { f = Filters(query = f.query) }
            }
            Column(Modifier.weight(1f).fillMaxHeight().padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Text("Library", fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                    Field(f.query, "Search my ${plural(all.size, "title")}", Modifier.weight(1f)) { f = Filters(f.status, f.pc, f.genres, f.length, it) }
                    Text(plural(shown.size, "title"), color = Look.quiet)
                }
                if (all.isEmpty()) Text(if (lib.refreshing) "Refreshing…" else "Your AniList list isn't here yet: log in to AniList, then refresh. Folders in the library folder show here once they are on this PC.", color = Look.quiet)
                LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    items(shown, key = { it.key }) { t ->
                        TitleCard(t, covers, below = {
                            if (t.entry == null && t.series != null) Text("Link to AniList", color = Look.accent, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.clickable { linking = t.series })
                        }) { openTitle(t) }
                    }
                }
            }
        }
        linking?.let { LinkDialog(lib, it) { linking = null } }
    }
}

@Composable
internal fun Group(title: String, content: @Composable () -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { Caps(title); content() }

@Composable
fun Field(value: String, placeholder: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) =
    Box(modifier.background(Look.soft).padding(horizontal = 16.dp, vertical = 14.dp)) {
        if (value.isEmpty()) Text(placeholder, color = Look.quiet, maxLines = 1)
        BasicTextField(value, onChange, singleLine = true, textStyle = Look.base.copy(fontSize = 16.sp), cursorBrush = SolidColor(Look.text), modifier = Modifier.fillMaxWidth())
    }

@Composable
fun LinkDialog(lib: LibraryModel, series: Series, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(series.name) }
    var found by remember { mutableStateOf<List<SeriesLinker.Found>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    fun search() = scope.launch {
        failed = false
        found = try { lib.search(text.trim()) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { failed = true; null }
    }
    LaunchedEffect(Unit) { search() }
    Overlay(close) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().background(Look.raised).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Link to AniList", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(series.name, color = Look.quiet, maxLines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Field(text, "Search AniList", Modifier.weight(1f)) { text = it }
                Btn("Search", primary = true) { search() }
            }
            when {
                failed -> Text("Can't reach AniList.", color = Look.quiet)
                found == null -> Text("Searching…", color = Look.quiet)
                found!!.isEmpty() -> Text("Nothing found.", color = Look.quiet)
                else -> Column(Modifier.verticalScroll(rememberScrollState()).widthIn(max = 520.dp)) {
                    found!!.forEach { r ->
                        Text(r.titles.distinct().joinToString(" · "), Modifier.fillMaxWidth().clickable { if (lib.entries.any { it.mediaId == r.id }) { lib.link(series.name, r.id); close() } else note = "That title isn't on your AniList list. Add it on AniList, refresh, then link it." }.padding(vertical = 12.dp), maxLines = 2)
                    }
                }
            }
            note?.let { Text(it, color = Look.accent) }
            Btn("Cancel", onClick = close)
        }
    }
}
