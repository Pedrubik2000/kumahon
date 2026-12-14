package kumahon.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chimahon.fetch.FetchJob
import eu.kanade.tachiyomi.data.coverage.CoverageMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

fun jobLine(j: FetchJob): String {
    val vols = "Vol. ${CoverageMatch.ranges(j.volumes)}"
    val via = sourceName(j.servedBy ?: j.source)
    return when (j.state) {
        FetchJob.State.RUNNING -> {
            val pct = if (j.total > 0 && j.step.startsWith("downloading")) " ${(j.bytes * 100 / j.total).toInt()}%" else ""
            "$vols · $via · ${j.step.replaceFirstChar { it.uppercase() }}$pct"
        }
        FetchJob.State.QUEUED -> "$vols · $via · " + (j.error?.let { "Trying again: $it" } ?: "Waiting")
        FetchJob.State.DONE -> "$vols · $via · Added"
        FetchJob.State.FAILED -> "$vols · ${j.error.orEmpty()}"
    }
}

fun megabytes(b: Long) = if (b >= 1L shl 30) "%.1f GB".format(b / (1L shl 30).toDouble()) else "${b shr 20} MB"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadsScreen(f: FetchService, lib: LibraryModel, library: File, open: (PcTitle) -> Unit) {
    f.tick
    var ticks by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); ticks++ } }
    val jobs = f.queue.jobs()
    val byTitle = jobs.groupBy { it.mediaId }
    val titles = lib.titles()
    ProvideTextStyle(Look.base) {
        Column(Modifier.fillMaxSize().background(Look.page).verticalScroll(rememberScrollState()).padding(32.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text("Downloads", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            if (jobs.isEmpty()) Text("Nothing is downloading. Pick missing volumes on a title page, then press Fetch.", color = Look.quiet)
            byTitle.forEach { (id, list) ->
                val t = titles.find { it.entry?.mediaId == id }
                val folder = list.first().folder
                val size by produceBytes(File(library, folder), ticks / 10 + list.size)
                Column(
                    Modifier.fillMaxWidth().background(Look.raised).then(if (t != null) Modifier.clickable { open(t) } else Modifier).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(t?.name ?: list.first().title, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (t != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        val active = list.filter { it.state == FetchJob.State.RUNNING || it.state == FetchJob.State.QUEUED }.flatMapTo(HashSet()) { it.volumes }
                        t.cells().forEach { c ->
                            val color = when {
                                c.state == Tile.READ -> Look.accent
                                c.state == Tile.HERE -> Look.softOnRaised
                                c.number in active -> Look.accent.copy(alpha = 0.4f)
                                else -> Look.panel
                            }
                            Box(Modifier.size(18.dp, 12.dp).background(color))
                        }
                    }
                    list.forEach { j ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(jobLine(j), Modifier.weight(1f), color = if (j.state == FetchJob.State.FAILED) Look.accent else Look.text, fontSize = 14.sp)
                            if (j.state == FetchJob.State.FAILED) Btn("Retry") { f.retry(j.id) }
                            if (j.state != FetchJob.State.DONE) Btn(if (j.state == FetchJob.State.FAILED) "Dismiss" else "Cancel") { f.cancel(j.id) }
                        }
                    }
                    Text("${megabytes(size)} on this PC", color = Look.quiet, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun produceBytes(dir: File, key: Int) = androidx.compose.runtime.produceState(0L, dir, key) { value = withContext(Dispatchers.IO) { folderBytes(dir) } }
