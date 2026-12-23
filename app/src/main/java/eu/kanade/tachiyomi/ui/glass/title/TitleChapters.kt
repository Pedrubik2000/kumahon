package eu.kanade.tachiyomi.ui.glass.title

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import chimahon.anilist.AniListLibraryEntry
import coil3.compose.AsyncImage
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassIcon
import eu.kanade.presentation.glass.Pill
import eu.kanade.tachiyomi.source.online.all.ChapterExtensions
import eu.kanade.tachiyomi.source.online.all.chapterName
import eu.kanade.tachiyomi.source.online.all.orderedChapterSources
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

internal class ChapterLine(val key: String, val draw: @Composable () -> Unit)

@Composable
internal fun ChapterTabs(chapters: Boolean, select: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Pill(stringResource(MR.strings.glass_chapters_tab_volumes), { select(false) }, primary = !chapters, small = true)
        Pill(stringResource(MR.strings.glass_chapters_tab_chapters), { select(true) }, primary = chapters, small = true)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun chapterLines(
    entry: AniListLibraryEntry,
    covers: Map<Int, String>,
    localCovers: Map<Int, File>,
): List<ChapterLine> {
    val prefs = remember { Injekt.get<UiPreferences>() }
    val pickPref = remember(entry.mediaId) { prefs.chapterPick(entry.mediaId) }
    val saved by pickPref.collectAsState()
    val order by prefs.chapterSourceOrder().collectAsState()
    val pick = ChapterPick.read(saved)
    var ask by remember(entry.mediaId) { mutableStateOf<String?>(null) }
    var menu by remember(entry.mediaId) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val extensions by ChapterExtensions.installed.collectAsState()
    val shelf = remember(entry.mediaId, entry.native, saved, order, ask, attempt, extensions) {
        chapterShelf(entry, pick, ask).catch { emit(ChapterShelf.Failed) }
    }
    val state by shelf.collectAsState(ChapterShelf.Loading)
    if (extensions.none { it.sources.isNotEmpty() } && state != ChapterShelf.Loading) {
        return listOf(ChapterLine("missing") {
            Text(stringResource(MR.strings.chapter_extension_missing), color = Glass.secondary)
        })
    }
    var toggled by remember(entry.mediaId, saved) { mutableStateOf(emptyMap<Int, Boolean>()) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val automatic = stringResource(MR.strings.glass_chapters_automatic)
    val shown = when (val current = state) {
        is ChapterShelf.Ready -> current.source
        is ChapterShelf.Choices -> current.source
        else -> pick?.source ?: automatic
    }
    return buildList {
        add(ChapterLine("source") {
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    Pill(
                        stringResource(MR.strings.glass_chapters_source, shown),
                        { menu = !menu },
                        small = true,
                        trailingIcon = if (menu) "chevUp" else "chevDown",
                    )
                }
                if (state is ChapterShelf.Ready) {
                    Pill(stringResource(MR.strings.glass_chapters_wrong), {
                        ask = shown
                    }, small = true)
                }
            }
        })
        if (menu) add(ChapterLine("sources") {
            FlowRow(
                Modifier.padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Pill(automatic, {
                    if (pick?.url?.isNotEmpty() == true) resetSeries(entry.mediaId)
                    savePick(entry.mediaId, null)
                    ask = null
                    menu = false
                }, primary = pick == null, small = true)
                orderedChapterSources(order).forEach { source ->
                    Pill(source.chapterName, {
                        if (pick?.source != source.chapterName) savePick(entry.mediaId, ChapterPick(source.chapterName))
                        ask = null
                        menu = false
                    }, primary = pick?.source == source.chapterName, small = true)
                }
            }
        })
        when (val current = state) {
            ChapterShelf.Loading -> add(ChapterLine("loading") {
                Text(stringResource(MR.strings.glass_chapters_loading), color = Glass.secondary)
            })
            ChapterShelf.Empty, ChapterShelf.Failed -> add(ChapterLine("retry") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (current == ChapterShelf.Empty) {
                            stringResource(MR.strings.glass_chapters_none, entry.native.orEmpty())
                        } else {
                            stringResource(MR.strings.glass_chapters_failed)
                        },
                        Modifier.weight(1f),
                        color = Glass.secondary,
                    )
                    Pill(stringResource(MR.strings.glass_title_volumes_retry), { attempt++ }, small = true)
                }
            })
            is ChapterShelf.Choices -> {
                add(ChapterLine("choose") {
                    Text(stringResource(MR.strings.glass_chapters_choose, current.source), fontWeight = FontWeight.SemiBold)
                })
                current.series.forEach { series ->
                    add(ChapterLine("series:${series.url}") {
                        Pill(series.title, {
                            resetSeries(entry.mediaId)
                            savePick(entry.mediaId, ChapterPick(current.source, series.url, series.title))
                            ask = null
                        }, modifier = Modifier.fillMaxWidth())
                    })
                }
            }
            is ChapterShelf.Ready -> {
                val open = openGroup(current.volumes)
                val regular = current.volumes.filterKeys { it != EXTRAS }.values.flatten().filter { it.number > 0 }
                val done = regular.filter { it.read }.maxByOrNull { it.number }
                val times = eu.kanade.tachiyomi.data.sync.ChapterSync.readTimes(prefs.chapterTimes(entry.mediaId).get())
                val partial = regular.filter {
                    !it.read && (it.lastPageRead > 0 || times[it.number]?.page == 0)
                }.maxByOrNull { it.number }
                val expected = (done?.number?.toInt() ?: entry.progress) + 1
                if (expected > 1 && regular.none { it.number == expected.toDouble() } && regular.any { it.number > expected }) {
                    add(ChapterLine("gap") {
                        Text("Chapter $expected is missing. Choose another source or tap a later chapter to skip.",
                            Modifier.clickable { menu = true }.padding(vertical = 12.dp), color = Glass.ice)
                    })
                }
                add(ChapterLine("pause") {
                    val pace = eu.kanade.tachiyomi.data.pace.Pace
                    val states by pace.all.collectAsState()
                    val now by pace.now.collectAsState()
                    val s = states[entry.mediaId]
                    val c = s?.cadence
                    if (s != null && s.on && !s.locked(now) && c?.ready == true) {
                        if (partial != null && partial.number > (done?.number ?: 0.0)) {
                            Text("Finish ${partial.numberText()} to pause.", color = Glass.secondary)
                        } else if (done != null && !(entry.mediaStatus == "FINISHED" && entry.chapters?.toDouble() == done.number)) {
                            val at = java.time.ZonedDateTime.now()
                            val whenNext = if (c.suggested) "for ${c.duration}" else "until " + chimahon.anilist.PaceLogic.day(at, chimahon.anilist.PaceLogic.unlockAt(at, c))
                            Text("Pause after ${done.numberText()} $whenNext", Modifier.clickable {
                                val volume = readVolumes(prefs.chapterVolumes(entry.mediaId).get())[done.number] ?: 0
                                pace.reading.pause(entry.mediaId, chimahon.anilist.Boundary(volume, chapter = done.numberText(), source = current.manga.source.toString()), c)
                            }.padding(vertical = 12.dp), color = Glass.ice)
                        }
                    }
                })
                for ((volume, chapters) in current.volumes) {
                    val expanded = toggled[volume] ?: (volume == open)
                    add(ChapterLine("volume:$volume") {
                        ChapterHeading(
                            volume, chapters, expanded,
                            volumeImage(localCovers[volume], covers[volume], null),
                        ) {
                            toggled = toggled + (volume to !expanded)
                        }
                    })
                    if (!expanded) continue
                    val stories = if (volume == EXTRAS) {
                        chapters.groupBy { extraStory(entry.mediaId, current.source, current.manga.url, it.number) }
                    } else {
                        mapOf(null to chapters)
                    }
                    for ((story, versions) in stories) {
                        if (story != null) add(ChapterLine("extra:$story") {
                            val title = when (story) {
                                ExtraStory.KICK_THE_CAN -> MR.strings.glass_extra_kick
                                ExtraStory.LOVE -> MR.strings.glass_extra_love
                                ExtraStory.GOD -> MR.strings.glass_extra_god
                            }
                            Text(
                                stringResource(title),
                                Modifier.padding(start = 16.dp, top = 12.dp),
                                fontWeight = FontWeight.Bold,
                                fontSize = Glass.label,
                            )
                        })
                        for (chapter in versions) {
                            val kept = current.kept[chapter.id] ?: Kept.NO
                            add(ChapterLine("chapter:${chapter.id}") {
                                ChapterItem(
                                    chapter,
                                    kept,
                                    { keepChapter(current.manga, chapter, kept) },
                                    { scope.launch { markChapter(entry.mediaId, chapter, !chapter.read) } },
                                ) {
                                    val active = eu.kanade.tachiyomi.data.pace.Pace.reading.title(entry.mediaId).active(System.currentTimeMillis())
                                    val mapped = volume.takeIf { it > 0 }
                                    if (active.all { it.limit.allowsChapter(chapter.numberText(), mapped, volume == EXTRAS) }) {
                                        context.startActivity(ReaderActivity.newIntent(context, current.manga.id, chapter.id))
                                    } else {
                                        android.widget.Toast.makeText(context, "This chapter is past the pause or its position is unknown.", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                }
                            })
                        }
                    }
                }
            }
        }
    }
}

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
            when {
                volume == EXTRAS -> stringResource(MR.strings.glass_chapters_extras)
                volume > 0 -> stringResource(MR.strings.glass_chapters_volume, volume)
                volume == 0 -> stringResource(MR.strings.glass_chapters_no_volume)
                chapters.size == 1 -> stringResource(MR.strings.glass_chapters_chapter, chapters.first().numberText())
                else -> stringResource(
                    MR.strings.glass_chapters_block,
                    chapters.last().numberText(),
                    chapters.first().numberText(),
                )
            },
            fontWeight = FontWeight.Bold,
            fontSize = Glass.label,
        )
        val count = if (unread == 0) {
            stringResource(MR.strings.glass_chapters_read)
        } else {
            stringResource(MR.strings.glass_chapters_unread, unread)
        }
        Text(
            if (volume <= 0 || chapters.size == 1) {
                count
            } else {
                stringResource(
                    MR.strings.glass_chapters_range,
                    chapters.last().numberText(),
                    chapters.first().numberText(),
                    count,
                )
            },
            Modifier.weight(1f),
            color = Glass.secondary,
            fontSize = Glass.body,
        )
        GlassIcon(if (expanded) "chevUp" else "chevDown")
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChapterItem(chapter: Chapter, kept: Kept, keep: () -> Unit, mark: () -> Unit, open: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = open, onLongClick = mark).heightIn(min = 44.dp).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(MR.strings.glass_chapters_chapter, chapter.numberText()),
            Modifier.weight(1f),
            fontWeight = FontWeight.SemiBold,
            color = if (chapter.read) Glass.secondary else Glass.ink,
            fontSize = Glass.label,
        )
        if (chapter.lastPageRead > 0 && !chapter.read) {
            Text(
                stringResource(MR.strings.glass_chapters_page, (chapter.lastPageRead + 1).toInt()),
                fontSize = Glass.body,
                color = Glass.secondary,
            )
        }
        if (!chapter.read) Box(Modifier.size(7.dp).background(Glass.ice, CircleShape))
        Pill(
            stringResource(
                when (kept) {
                    Kept.NO -> MR.strings.glass_chapters_keep
                    Kept.SAVING -> MR.strings.glass_chapters_saving
                    Kept.YES -> MR.strings.glass_chapters_kept
                },
            ),
            keep,
            small = true,
            icon = if (kept == Kept.YES) "check" else "download",
        )
    }
}
