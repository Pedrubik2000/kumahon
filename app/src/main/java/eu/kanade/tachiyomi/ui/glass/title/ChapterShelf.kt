package eu.kanade.tachiyomi.ui.glass.title

import chimahon.anilist.AniListLibraryEntry
import eu.kanade.domain.chapter.interactor.SyncChaptersWithSource
import eu.kanade.tachiyomi.data.mangadex.VolumeCovers
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.all.Klmanga
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import mihon.domain.manga.model.toDomainManga
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.text.Normalizer

internal sealed interface ChapterShelf {
    data object Loading : ChapterShelf
    data object Failed : ChapterShelf
    data object Empty : ChapterShelf
    data class Choices(val series: List<SManga>) : ChapterShelf
    data class Ready(val mangaId: Long, val volumes: Map<Int, List<Chapter>>) : ChapterShelf
}

internal fun chapterGroups(chapters: List<Chapter>, volumes: Map<Double, Int>): Map<Int, List<Chapter>> =
    chapters.sortedByDescending { it.chapterNumber }
        .groupBy { volumes[it.chapterNumber] ?: 0 }
        .toSortedMap(compareByDescending<Int> { it == 0 }.thenByDescending { it })

private fun matchTitle(title: String) = Normalizer.normalize(title, Normalizer.Form.NFKC)
    .filterNot { it.isWhitespace() }.lowercase()

internal fun chapterShelf(entry: AniListLibraryEntry, choice: String?): Flow<ChapterShelf> = flow {
    emit(ChapterShelf.Loading)
    val manager = Injekt.get<SourceManager>()
    manager.isInitialized.first { it }
    val source = manager.getOnlineSources().filterIsInstance<Klmanga>().single()
    val query = entry.native.orEmpty().trim()
    val results = source.getSearchManga(1, query, FilterList()).mangas
    if (results.isEmpty()) {
        emit(ChapterShelf.Empty)
        return@flow
    }
    val series = if (choice == null) {
        results.singleOrNull { matchTitle(it.title) == matchTitle(query) }
    } else {
        results.firstOrNull { it.url == choice }
    }
    if (series == null) {
        emit(ChapterShelf.Choices(results))
        return@flow
    }
    val remote = source.getMangaUpdate(series, emptyList(), fetchDetails = false, fetchChapters = true)
    if (remote.chapters.isEmpty()) {
        emit(ChapterShelf.Empty)
        return@flow
    }
    val manga = Injekt.get<NetworkToLocalManga>()(series.toDomainManga(source.id), updateInfo = false)
    Injekt.get<SyncChaptersWithSource>().await(remote.chapters, manga, source)
    val mapping = try {
        Injekt.get<VolumeCovers>().chapterVolumes(entry)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyMap()
    }
    emitAll(
        Injekt.get<ChapterRepository>().getChapterByMangaIdAsFlow(manga.id).map {
            ChapterShelf.Ready(manga.id, chapterGroups(it, mapping))
        },
    )
}.flowOn(Dispatchers.IO)
