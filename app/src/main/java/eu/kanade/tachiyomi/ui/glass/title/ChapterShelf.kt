package eu.kanade.tachiyomi.ui.glass.title

import chimahon.anilist.AniListLibraryEntry
import eu.kanade.domain.chapter.interactor.SyncChaptersWithSource
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.mangadex.VolumeCovers
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.online.all.orderedChapterSources
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import mihon.domain.manga.model.toDomainManga
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.text.Normalizer

internal data class ChapterPick(val source: String, val url: String = "", val title: String = "") {
    fun save() = listOf(source, url, title.replace('\t', ' ')).joinToString("\t")

    companion object {
        fun read(saved: String): ChapterPick? {
            val parts = saved.split('\t')
            return if (parts.size == 3 && parts[0].isNotBlank()) ChapterPick(parts[0], parts[1], parts[2]) else null
        }
    }
}

internal enum class Kept { NO, SAVING, YES }

internal sealed interface ChapterShelf {
    data object Loading : ChapterShelf
    data object Failed : ChapterShelf
    data object Empty : ChapterShelf
    data class Choices(val source: String, val series: List<SManga>) : ChapterShelf
    data class Ready(
        val source: String,
        val manga: Manga,
        val volumes: Map<Int, List<Chapter>>,
        val kept: Map<Long, Kept>,
    ) : ChapterShelf
}

internal sealed interface Lookup<out S> {
    data class Hit<S>(val source: S, val series: SManga, val chapters: List<SChapter>) : Lookup<S>
    data class Ask<S>(val source: S, val series: List<SManga>) : Lookup<S>
    data object Nothing : Lookup<kotlin.Nothing>
    data object Down : Lookup<kotlin.Nothing>
}

internal fun chapterGroups(chapters: List<Chapter>, volumes: Map<Double, Int>): Map<Int, List<Chapter>> =
    chapters.sortedByDescending { it.chapterNumber }
        .groupBy { volumes[it.chapterNumber] ?: 0 }
        .toSortedMap(compareByDescending<Int> { it == 0 }.thenByDescending { it })

private fun matchTitle(title: String) = Normalizer.normalize(title, Normalizer.Form.NFKC)
    .filterNot { it.isWhitespace() }.lowercase()

internal suspend fun <S> lookUp(
    sources: List<S>,
    titles: List<String>,
    ask: Boolean,
    search: suspend (S, String) -> List<SManga>,
    chapters: suspend (S, SManga) -> List<SChapter>,
): Lookup<S> {
    val wanted = titles.map(::matchTitle).toSet()
    var choices: Lookup.Ask<S>? = null
    var down = 0
    for (source in sources) {
        try {
            val seen = mutableListOf<SManga>()
            for (title in titles) {
                val results = search(source, title)
                seen += results
                if (ask) continue
                val series = results.singleOrNull { matchTitle(it.title) in wanted } ?: continue
                val list = chapters(source, series)
                if (list.isNotEmpty()) return Lookup.Hit(source, series, list)
                break
            }
            if (choices == null && seen.isNotEmpty()) choices = Lookup.Ask(source, seen.distinctBy { it.url })
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            down++
        }
    }
    return choices ?: if (down == sources.size) Lookup.Down else Lookup.Nothing
}

internal fun chapterShelf(entry: AniListLibraryEntry, pick: ChapterPick?, ask: Boolean): Flow<ChapterShelf> = flow {
    emit(ChapterShelf.Loading)
    val manager = Injekt.get<SourceManager>()
    manager.isInitialized.first { it }
    val ordered = orderedChapterSources(Injekt.get<UiPreferences>().chapterSourceOrder().get())
    val picked = ordered.firstOrNull { it.name == pick?.source }
    val chapters: suspend (HttpSource, SManga) -> List<SChapter> = { source, series ->
        source.getMangaUpdate(series, emptyList(), fetchDetails = false, fetchChapters = true).chapters
    }
    val found = if (picked != null && pick!!.url.isNotEmpty() && !ask) {
        val series = SManga.create().apply {
            url = pick.url
            title = pick.title
        }
        val list = chapters(picked, series)
        if (list.isEmpty()) Lookup.Nothing else Lookup.Hit(picked, series, list)
    } else {
        lookUp(
            if (picked == null) ordered else listOf(picked),
            listOfNotNull(entry.native, entry.romaji, entry.english).map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            ask,
            { source, title -> source.getSearchManga(1, title, FilterList()).mangas },
            chapters,
        )
    }
    when (found) {
        Lookup.Nothing -> emit(ChapterShelf.Empty)
        Lookup.Down -> emit(ChapterShelf.Failed)
        is Lookup.Ask -> emit(ChapterShelf.Choices(found.source.name, found.series))
        is Lookup.Hit -> {
            val source = found.source
            val manga = Injekt.get<NetworkToLocalManga>()(found.series.toDomainManga(source.id), updateInfo = false)
            Injekt.get<SyncChaptersWithSource>().await(found.chapters, manga, source)
            val mapping = try {
                Injekt.get<VolumeCovers>().chapterVolumes(entry)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyMap()
            }
            val downloads = Injekt.get<DownloadManager>()
            emitAll(
                combine(
                    Injekt.get<ChapterRepository>().getChapterByMangaIdAsFlow(manga.id),
                    downloads.queueState,
                    Injekt.get<DownloadCache>().changes,
                ) { list, queue, _ ->
                    val saving = queue.map { it.chapter.id }.toSet()
                    val kept = list.associate { chapter ->
                        chapter.id to when {
                            chapter.id in saving -> Kept.SAVING
                            downloads.isChapterDownloaded(
                                chapter.name, chapter.scanlator, chapter.url, manga.title, manga.source,
                            ) -> Kept.YES
                            else -> Kept.NO
                        }
                    }
                    ChapterShelf.Ready(source.name, manga, chapterGroups(list, mapping), kept)
                },
            )
        }
    }
}.flowOn(Dispatchers.IO)

internal fun keepChapter(manga: Manga, chapter: Chapter, state: Kept) {
    val downloads = Injekt.get<DownloadManager>()
    when (state) {
        Kept.NO -> downloads.downloadChapters(manga, listOf(chapter))
        Kept.SAVING -> downloads.getQueuedDownloadOrNull(chapter.id)?.let { downloads.cancelQueuedDownloads(listOf(it)) }
        Kept.YES -> Injekt.get<SourceManager>().get(manga.source)?.let {
            downloads.deleteChapters(listOf(chapter), manga, it, ignoreCategoryExclusion = true)
        }
    }
}
