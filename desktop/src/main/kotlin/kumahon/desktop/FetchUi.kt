package kumahon.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chimahon.fetch.FetchPlan
import chimahon.fetch.FetchSpec
import chimahon.fetch.NoTorrents
import chimahon.fetch.RdSources
import eu.kanade.tachiyomi.data.coverage.Coverage
import eu.kanade.tachiyomi.data.coverage.CoverageMatch
import eu.kanade.tachiyomi.data.download.TorrentDownload

class TitleFetch(val sources: SourcesModel, val service: FetchService, val hasToken: () -> Boolean, val torrentOn: () -> Boolean, val links: () -> Map<String, Long>)

private val IP_NOTICE = "The people sharing this file can see your internet address (IP) while it downloads. A VPN hides it; that choice is yours."
private val SHARE_NOTICE = "While it downloads, kumahon also sends parts of the file to others. It stops when the download ends."
private val DATA_NOTICE = "It uses data. Wi-Fi is better."

fun sourceName(id: Long) = RdSources.byId(id)?.name ?: "source $id"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SourceBars(t: PcTitle, count: Int, f: TitleFetch) {
    val e = t.entry ?: return
    LaunchedEffect(e.mediaId) { f.sources.load(e) }
    val list = f.sources.of(e.mediaId)
    val busy = e.mediaId in f.sources.loading
    val here = t.cells().filter { it.file != null }.mapTo(HashSet()) { it.number }
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Sources", Modifier.weight(1f), fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Text(if (busy) "Looking…" else "Refresh sources", Modifier.clickable(enabled = !busy) { f.sources.load(e, true) }.padding(8.dp), color = if (busy) Look.quiet else Look.accent, fontSize = 13.sp)
        }
        RdSources.all.forEach { s ->
            val c = list.find { it.sourceId == s.id }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                Text(s.name, Modifier.width(150.dp), color = Look.quiet, fontSize = 13.sp, maxLines = 1)
                when {
                    c == null -> Text("…", color = Look.quiet, fontSize = 13.sp)
                    c.state == Coverage.State.NOT_FOUND -> Text("not on this source", color = Look.quiet, fontSize = 13.sp)
                    c.state != Coverage.State.FOUND -> Text(c.message ?: "Could not read this source", color = Look.quiet, fontSize = 13.sp)
                    else -> FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (n in 1..maxOf(count, c.volumes.keys.maxOrNull() ?: 0)) {
                            val has = n in c.volumes
                            Box(
                                Modifier.size(22.dp, 16.dp).background(if (has) Look.accent.copy(alpha = if (n in here) 0.35f else 1f) else Look.panel),
                                contentAlignment = Alignment.Center,
                            ) { Text("$n", color = if (has && n !in here) Look.page else Look.quiet, fontSize = 9.sp, maxLines = 1, softWrap = false) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FetchBar(t: PcTitle, picked: Set<Int>, clear: () -> Unit, f: TitleFetch, say: (String) -> Unit) {
    val e = t.entry ?: return
    var asking by remember { mutableStateOf(false) }
    var torrent by remember { mutableStateOf<TorrentDownload.Option?>(null) }
    var torrents by remember { mutableStateOf(false) }
    val order = f.sources.of(e.mediaId)
    val here = t.cells().filter { it.file != null }.mapTo(HashSet()) { it.number }
    val folder = t.series?.name ?: freeFolder(folderFor(e.romaji ?: e.native ?: e.english ?: "Untitled"), e.mediaId, f.links())
    val title = e.native ?: e.romaji ?: folder
    if (picked.isEmpty()) return
    Row(Modifier.fillMaxWidth().background(Look.raised).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Vol. ${CoverageMatch.ranges(picked)}", Modifier.weight(1f), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        Btn("Clear", onClick = clear)
        Btn("Fetch ${picked.size}", primary = true) { asking = true }
    }
    if (asking) {
        val plan = FetchPlan.plan(picked, order)
        val options = TorrentDownload.options(picked, here, order)
        val adds = plan.flatMap { p -> p.volumes.filter { it !in here } }
        Overlay({ asking = false }) {
            Column(Modifier.widthIn(max = 560.dp).background(Look.raised).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (plan.isEmpty()) {
                    Text("No source has vol. ${CoverageMatch.ranges(picked)}", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                } else {
                    Text("Fetch vol. ${CoverageMatch.ranges(adds)}?", fontSize = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    plan.forEach { p ->
                        val (already, new) = p.volumes.partition { it in here }
                        val name = sourceName(p.source)
                        Text(
                            when {
                                already.isNotEmpty() -> "Pack of vol. ${CoverageMatch.ranges(p.volumes)} · $name: adds ${CoverageMatch.ranges(new)}, ${CoverageMatch.ranges(already)} already here"
                                p.volumes.size > 1 -> "Vol. ${CoverageMatch.ranges(p.volumes)} comes as one pack · $name"
                                else -> "Vol. ${CoverageMatch.ranges(p.volumes)} · $name"
                            },
                            fontSize = 14.sp,
                        )
                    }
                    if (!f.hasToken()) Text(NO_TOKEN, color = Look.quiet, fontSize = 13.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (plan.isNotEmpty()) Btn("Fetch", Modifier.weight(1f), primary = true, enabled = f.hasToken()) {
                        f.service.enqueue(e.mediaId, title, folder, plan)
                        say("Queued vol. ${CoverageMatch.ranges(adds)}: see Downloads")
                        asking = false
                        clear()
                    }
                    if (options.isNotEmpty()) Btn("Torrent", Modifier.weight(1f)) { torrent = options.first(); torrents = true; asking = false }
                    Btn("Cancel", Modifier.weight(1f)) { asking = false }
                }
            }
        }
    }
    val option = torrent
    if (torrents && option != null) {
        val on = f.torrentOn()
        Overlay({ torrents = false }) {
            Column(Modifier.widthIn(max = 560.dp).background(Look.raised).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Before it starts", fontSize = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Text("Vol. ${CoverageMatch.ranges(option.adds)} · ${option.sourceName}" + (option.size?.let { " · $it" } ?: ""), fontSize = 14.sp)
                Text(
                    when (option.seeders) { null -> "Not known how many share it"; 0 -> "Nobody is sharing it now"; else -> "${option.seeders} sharing it" },
                    color = Look.quiet, fontSize = 13.sp,
                )
                Text(IP_NOTICE, fontSize = 13.sp)
                Text(SHARE_NOTICE, fontSize = 13.sp)
                Text(DATA_NOTICE, fontSize = 13.sp)
                if (!on) Text(NoTorrents.UNAVAILABLE, color = Look.accent, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Btn("Start", Modifier.weight(1f), primary = true, enabled = on) {
                        f.service.enqueue(e.mediaId, title, folder, listOf(FetchSpec(option.sourceId, option.magnet, option.adds, emptyList())), onDevice = true)
                        say("Torrent queued: see Downloads")
                        torrents = false
                        clear()
                    }
                    Btn("Cancel", Modifier.weight(1f)) { torrents = false }
                }
            }
        }
    }
}
