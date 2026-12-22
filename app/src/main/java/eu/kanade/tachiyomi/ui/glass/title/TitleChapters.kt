package eu.kanade.tachiyomi.ui.glass.title

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import chimahon.anilist.AniListLibraryEntry
import coil3.compose.AsyncImage
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassIcon
import eu.kanade.presentation.glass.Pill
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import kotlinx.coroutines.flow.catch
import tachiyomi.domain.chapter.model.Chapter
import java.io.File

internal class ChapterLine(val key: String, val draw: @Composable () -> Unit)

@Composable
internal fun ChapterTabs(chapters: Boolean, select: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Pill("Volumes", { select(false) }, primary = !chapters, small = true)
        Pill("Chapters", { select(true) }, primary = chapters, small = true)
    }
}

@Composable
internal fun chapterLines(
    entry: AniListLibraryEntry,
    covers: Map<Int, String>,
    localCovers: Map<Int, File>,
): List<ChapterLine> {
    var choice by rememberSaveable(entry.mediaId) { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val shelf = remember(entry.mediaId, entry.native, choice, attempt) {
        chapterShelf(entry, choice).catch { emit(ChapterShelf.Failed) }
    }
    val state by shelf.collectAsStateWithLifecycle(ChapterShelf.Loading)
    var toggled by remember(entry.mediaId, choice) { mutableStateOf(emptySet<Int>()) }
    val context = LocalContext.current
    return buildList {
        add(ChapterLine("source") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Source  ·  Klmanga", Modifier.weight(1f), color = Glass.secondary, fontSize = Glass.body)
                if (state is ChapterShelf.Ready) {
                    Pill("Wrong series?", { choice = "" }, small = true)
                }
            }
        })
        when (val current = state) {
            ChapterShelf.Loading -> add(ChapterLine("loading") { Text("Loading chapters…", color = Glass.secondary) })
            ChapterShelf.Empty, ChapterShelf.Failed -> add(ChapterLine("retry") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (current == ChapterShelf.Empty) "No chapters found for ${entry.native}." else "Couldn’t load chapters.",
                        Modifier.weight(1f),
                        color = Glass.secondary,
                    )
                    Pill("Retry", { attempt++ }, small = true)
                }
            })
            is ChapterShelf.Choices -> {
                add(ChapterLine("choose") { Text("Choose a series", fontWeight = FontWeight.SemiBold) })
                current.series.forEach { series ->
                    add(ChapterLine("series:${series.url}") {
                        Pill(series.title, { choice = series.url }, modifier = Modifier.fillMaxWidth())
                    })
                }
            }
            is ChapterShelf.Ready -> {
                val firstVolume = current.volumes.keys.firstOrNull { it > 0 }
                for ((volume, chapters) in current.volumes) {
                    val expanded = (volume == 0 || volume == firstVolume) xor (volume in toggled)
                    add(ChapterLine("volume:$volume") {
                        ChapterHeading(
                            volume, chapters, expanded,
                            volumeImage(localCovers[volume], covers[volume], null),
                        ) {
                            toggled = if (volume in toggled) toggled - volume else toggled + volume
                        }
                    })
                    if (expanded) chapters.forEach { chapter ->
                        add(ChapterLine("chapter:${chapter.id}") {
                            ChapterItem(chapter) {
                                context.startActivity(ReaderActivity.newIntent(context, current.mangaId, chapter.id))
                            }
                        })
                    }
                }
            }
        }
    }
}

private fun Chapter.numberText() = chapterNumber.toString().removeSuffix(".0")

@Composable
private fun ChapterHeading(volume: Int, chapters: List<Chapter>, expanded: Boolean, cover: Any?, toggle: () -> Unit) {
    val unread = chapters.count { !it.read }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = toggle).heightIn(min = 52.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (cover != null) {
            AsyncImage(cover, null, Modifier.size(28.dp, 40.dp), contentScale = ContentScale.Crop)
        }
        Text(
            if (volume == 0) "Volume unknown" else "Vol. $volume",
            fontWeight = FontWeight.Bold,
            fontSize = Glass.label,
        )
        val range = if (volume == 0 || chapters.size == 1) "" else {
            "Ch. ${chapters.last().numberText()}–${chapters.first().numberText()} · "
        }
        Text(
            range + if (unread == 0) "Read" else "$unread unread",
            Modifier.weight(1f),
            color = Glass.secondary,
            fontSize = Glass.body,
        )
        GlassIcon(if (expanded) "chevUp" else "chevDown")
    }
}

@Composable
private fun ChapterItem(chapter: Chapter, open: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = open).heightIn(min = 44.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "Ch. ${chapter.numberText()}",
            Modifier.weight(1f),
            fontWeight = FontWeight.SemiBold,
            color = if (chapter.read) Glass.secondary else Glass.ink,
            fontSize = Glass.label,
        )
        if (chapter.lastPageRead > 0 && !chapter.read) {
            Text("Page ${chapter.lastPageRead + 1}", fontSize = Glass.body, color = Glass.secondary)
        }
        if (!chapter.read) Box(Modifier.size(7.dp).background(Glass.ice, CircleShape))
    }
}
