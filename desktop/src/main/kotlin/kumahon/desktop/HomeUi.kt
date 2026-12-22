package kumahon.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chimahon.settings.SharedHome
import kotlinx.coroutines.delay
import java.io.File

fun heroLine(t: PcTitle, next: Cell?): String {
    val place = t.place?.takeIf { p -> next != null && p.volume == next.number.toDouble() }
    return listOfNotNull(
        next?.let { if (place != null) "Vol. ${it.number} · page ${place.page + 1}" else "Vol. ${it.number}" },
        t.total?.let { "${t.read.coerceAtMost(it)} of ${plural(it, "volume")} read" },
    ).joinToString(" · ")
}

@Composable
fun HomeScreen(lib: LibraryModel, covers: CoverCache?, pace: PcPace?, goSettings: () -> Unit, openTitle: (PcTitle) -> Unit, read: (Series, File) -> Unit) {
    val titles = lib.titles()
    var reading by remember { mutableStateOf(Sort.RECENT) }
    var planning by remember { mutableStateOf(Sort.ADDED) }
    val own = pace?.engine?.all?.collectAsState()?.value.orEmpty()
    val shared = lib.shared
    val now by produceState(System.currentTimeMillis(), own, shared) {
        while (true) {
            value = System.currentTimeMillis()
            val next = (own.values.map { it.expiry } + SharedHome.locks(shared, value).values).filter { it > value }.minOrNull() ?: break
            delay((next - value + 100).coerceAtMost(60_000))
        }
    }
    val held = own.filterValues { it.locked(now) }.keys + SharedHome.locks(shared, now).keys
    val totals = SharedHome.total(shared)
    val planned = Titles.planning(titles, planning)
    val hero = Titles.hero(titles, held, planned, totals)
    ProvideTextStyle(Look.base) {
        Column(Modifier.fillMaxSize().background(Look.page).verticalScroll(rememberScrollState()).padding(32.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
            if (hero != null) Hero(hero, covers, openTitle, read, pace?.reading?.titles?.collectAsState()?.value?.get(hero.entry?.mediaId))
            if (lib.token == null) {
                Column(Modifier.fillMaxWidth().background(Look.raised).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Log in to AniList to see your lists", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Reading and Plan to read come from your AniList list. Folders on this PC are in Library, under On this PC.", color = Look.quiet)
                    Btn("Open Settings", primary = true, onClick = goSettings)
                }
            } else {
                if (lib.refreshing) Text("Refreshing…", color = Look.quiet)
                else if (lib.offline) Text("Can't reach AniList: showing the last list.", color = Look.quiet)
                if (lib.entries.isEmpty() && !lib.refreshing) Text("Your AniList list isn't here yet: log in to AniList, then refresh.", color = Look.quiet)
                ShelfRow("Reading", Titles.reading(titles, reading, totals), Sort.READING, reading, { reading = it }, covers, openTitle)
                ShelfRow("Plan to read", planned, Sort.PLANNING, planning, { planning = it }, covers, openTitle)
            }
        }
    }
}

@Composable
private fun Hero(t: PcTitle, covers: CoverCache?, openTitle: (PcTitle) -> Unit, read: (Series, File) -> Unit, reading: chimahon.anilist.ReadingTitle?) {
    val chapters = reading?.chapters == true
    val next = t.next().takeUnless { chapters }
    Row(Modifier.fillMaxWidth().background(Look.raised).padding(24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Cover(covers, t.entry?.cover, Modifier.size(150.dp, 215.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Caps(if (t.place != null && t.unreadHere) "Continue reading" else if (t.entry?.status in Shelf.PLANNING.statuses) "Plan to read" else "Reading")
            Text(t.name, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (chapters) reading?.position ?: "Chapters on Android" else heroLine(t, next), color = Look.quiet)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (next?.file != null && t.series != null) Btn("Resume", primary = true) { read(t.series, next.file) }
                Btn(if (chapters) "Chapters" else "Volumes", primary = next?.file == null) { openTitle(t) }
            }
        }
    }
}

@Composable
private fun ShelfRow(title: String, list: List<PcTitle>, sorts: List<Sort>, sort: Sort, pick: (Sort) -> Unit, covers: CoverCache?, openTitle: (PcTitle) -> Unit) {
    if (list.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.padding(end = 24.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            for (s in sorts) Opt(s.label, s == sort) { pick(s) }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(list, key = { it.key }) { t -> TitleCard(t, covers, Modifier.width(130.dp)) { openTitle(t) } }
        }
    }
}

@Composable
fun TitleCard(t: PcTitle, covers: CoverCache?, modifier: Modifier = Modifier, below: @Composable () -> Unit = {}, onClick: () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Cover(covers, t.entry?.cover, Modifier.fillMaxWidth().height(190.dp).clickable(onClick = onClick))
        Text(t.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(if (t.here > 0) "${t.here} on this PC" else "None on this PC", color = Look.quiet, fontSize = 12.sp, maxLines = 1)
        below()
    }
}
