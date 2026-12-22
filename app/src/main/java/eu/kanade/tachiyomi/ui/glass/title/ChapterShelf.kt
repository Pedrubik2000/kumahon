package eu.kanade.tachiyomi.ui.glass.title

import chimahon.anilist.AniListLibraryEntry
import eu.kanade.domain.chapter.interactor.SyncChaptersWithSource
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.mangadex.VolumeCovers
import eu.kanade.tachiyomi.data.sync.ChapterSync
import eu.kanade.tachiyomi.data.sync.HomeShare
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.online.all.ChapterExtensions
import eu.kanade.tachiyomi.source.online.all.chapterSources
import eu.kanade.tachiyomi.source.online.all.chapterName
import eu.kanade.tachiyomi.source.online.all.orderedChapterSources
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import mihon.domain.manga.model.toDomainManga
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.manga.interactor.GetManga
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

internal fun savePick(mediaId: Long, pick: ChapterPick?) {
    val prefs = Injekt.get<UiPreferences>()
    if (pick == null) prefs.chapterPick(mediaId).delete() else prefs.chapterPick(mediaId).set(pick.save())
    prefs.chapterPickedAt(mediaId).set(System.currentTimeMillis())
    ChapterSync.changed()
}

internal fun resetSeries(mediaId: Long) {
    val prefs = Injekt.get<UiPreferences>()
    prefs.chapterMangas(mediaId).delete()
    prefs.chapterMarks(mediaId).delete()
    prefs.chapterTimes(mediaId).delete()
    prefs.chapterSince(mediaId).set(System.currentTimeMillis())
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

internal const val EXTRAS = Int.MIN_VALUE

internal enum class ExtraStory { KICK_THE_CAN, LOVE, GOD }

internal fun extraStory(mediaId: Long, source: String, url: String, number: Double): ExtraStory? {
    if (mediaId != 132029L || source != "Manga Rw" || url.substringBefore('?').trimEnd('/').substringAfterLast('/') != "1424") return null
    return when (number) {
        26.5, 41.5 -> ExtraStory.KICK_THE_CAN
        30.5 -> ExtraStory.LOVE
        61.5 -> ExtraStory.GOD
        else -> null
    }
}

internal fun chapterGroups(chapters: List<Chapter>, volumes: Map<Double, Int>): Map<Int, List<Chapter>> {
    val last = volumes.keys.maxOrNull() ?: 0.0
    return chapters.sortedByDescending { it.chapterNumber }
        .groupBy {
            val n = it.number
            volumes[n] ?: if (n < last && n % 1.0 == 0.5 && n - 0.5 in volumes) EXTRAS else chapterBlock(n)
        }
        .toSortedMap(compareBy<Int> { it == EXTRAS }.thenByDescending { it <= 0 }.thenByDescending { Math.abs(it) })
}

internal const val CHAPTER_BLOCK = 10

internal fun chapterBlock(number: Double): Int =
    if (number < 0) 0 else -(((Math.floor(number).toInt() - 1).coerceAtLeast(0) / CHAPTER_BLOCK) + 1)

internal fun openGroup(groups: Map<Int, List<Chapter>>): Int? {
    val numbered = groups.filterKeys { it != EXTRAS }.flatMap { (group, chapters) -> chapters.filter { it.chapterNumber >= 0 }.map { group to it } }
    val last = numbered.filter { it.second.read || it.second.lastPageRead > 0 }.maxOfOrNull { it.second.number }
    val next = if (last == null) {
        null
    } else {
        numbered.filter { !it.second.read && it.second.number >= last }.minByOrNull { it.second.number }
    }
    return next?.first ?: groups.keys.firstOrNull()
}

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
        val seen = mutableListOf<SManga>()
        var failed = false
        for (title in titles) {
            try {
                val results = search(source, title)
                seen += results
                if (ask) continue
                val series = results.singleOrNull { matchTitle(it.title) in wanted } ?: continue
                val list = chapters(source, series)
                if (list.isNotEmpty()) return Lookup.Hit(source, series, list)
                break
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            }
        }
        if (choices == null && seen.isNotEmpty()) choices = Lookup.Ask(source, seen.distinctBy { it.url })
        if (failed && seen.isEmpty()) down++
    }
    return choices ?: if (down == sources.size) Lookup.Down else Lookup.Nothing
}

internal suspend fun sourceSearch(source: HttpSource, title: String) =
    extensionCall { source.getSearchManga(1, title, source.getFilterList()).mangas }

internal suspend fun sourceChapters(source: HttpSource, series: SManga) =
    extensionCall { source.getMangaUpdate(series, emptyList(), fetchDetails = false, fetchChapters = true).chapters }

private inline fun <T> extensionCall(block: () -> T): T = try {
    block()
} catch (e: LinkageError) {
    throw IllegalStateException(e)
}

internal fun mergedMarks(target: List<Chapter>, others: List<Chapter>): List<ChapterUpdate> {
    val byNumber = others.filter { it.chapterNumber >= 0 }.groupBy { it.number }
    return target.mapNotNull { chapter ->
        val same = byNumber[chapter.number].orEmpty()
        val read = chapter.read || same.any { it.read }
        val page = if (read) chapter.lastPageRead else maxOf(chapter.lastPageRead, same.maxOfOrNull { it.lastPageRead } ?: 0)
        if (read == chapter.read && page == chapter.lastPageRead) {
            null
        } else {
            ChapterUpdate(chapter.id, read = read, lastPageRead = page)
        }
    }
}

private suspend fun adopt(mediaId: Long, titles: List<String>, hit: Lookup.Hit<HttpSource>): Manga {
    val prefs = Injekt.get<UiPreferences>()
    val repository = Injekt.get<ChapterRepository>()
    val manga = Injekt.get<NetworkToLocalManga>()(hit.series.toDomainManga(hit.source.id), updateInfo = false)
    Injekt.get<SyncChaptersWithSource>().await(hit.chapters, manga, hit.source)
    val known = prefs.chapterMangas(mediaId)
    val others = known.get().mapNotNull { it.toLongOrNull() }.filter { it != manga.id }
        .flatMap { repository.getChapterByMangaId(it) }
    repository.updateAll(mergedMarks(repository.getChapterByMangaId(manga.id), others))
    known.set(known.get() + manga.id.toString())
    ChapterSync.take(HomeShare.chapterParts(), mediaId)
    prefs.chapterTitle(manga.id).set((listOf(mediaId.toString()) + titles).joinToString("\n"))
    ChapterNews.seen(mediaId, hit.chapters.maxOf { it.chapter_number.toDouble() })
    return manga
}

internal suspend fun markChapter(mediaId: Long, chapter: Chapter, read: Boolean) = withIOContext {
    val repository = Injekt.get<ChapterRepository>()
    val copies = Injekt.get<UiPreferences>().chapterMangas(mediaId).get().mapNotNull { it.toLongOrNull() } + chapter.mangaId
    repository.updateAll(
        copies.distinct().flatMap { repository.getChapterByMangaId(it) }
            .filter { it.id == chapter.id || (chapter.chapterNumber >= 0 && it.number == chapter.number) }
            .map { ChapterUpdate(it.id, read = read, lastPageRead = 0) },
    )
    if (chapter.chapterNumber >= 0) ChapterSync.marked(mediaId, chapter.number, read)
}

internal data class Switched(val mangaId: Long, val chapterId: Long)

internal suspend fun switchChapterSource(manga: Manga, chapter: Chapter, name: String): Switched? = withIOContext {
    try {
        val prefs = Injekt.get<UiPreferences>()
        val saved = prefs.chapterTitle(manga.id).get().lines()
        val mediaId = saved.first().toLongOrNull() ?: return@withIOContext null
        val source = chapterSources.firstOrNull { it.chapterName == name } ?: return@withIOContext null
        val known = knownSeries(mediaId, source)
        val hit = if (known != null) {
            Lookup.Hit(source, known, sourceChapters(source, known))
        } else {
            lookUp(listOf(source), saved.drop(1), false, ::sourceSearch, ::sourceChapters) as? Lookup.Hit
                ?: return@withIOContext null
        }
        val target = adopt(mediaId, saved.drop(1), hit)
        val same = Injekt.get<ChapterRepository>().getChapterByMangaId(target.id)
            .firstOrNull { it.number == chapter.number } ?: return@withIOContext null
        val kept = Injekt.get<DownloadManager>().isChapterDownloaded(
            same.name, same.scanlator, same.url, target.title, target.source,
        )
        if (!kept) {
            val cache = Injekt.get<ChapterCache>()
            val cached = try {
                cache.getPageListFromCache(same).isNotEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (!cached) {
                val remote = hit.chapters.firstOrNull { it.url == same.url } ?: return@withIOContext null
                val pages = extensionCall { source.getPageList(remote) }
                if (pages.isEmpty()) return@withIOContext null
                cache.putPageListToCache(same, pages)
            }
        }
        savePick(mediaId, ChapterPick(name, hit.series.url, hit.series.title))
        Switched(target.id, same.id)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

internal fun chapterShelf(entry: AniListLibraryEntry, pick: ChapterPick?, ask: String?): Flow<ChapterShelf> = flow {
    emit(ChapterShelf.Loading)
    val manager = Injekt.get<SourceManager>()
    manager.isInitialized.first { it }
    val ordered = orderedChapterSources(Injekt.get<UiPreferences>().chapterSourceOrder().get())
    val picked = ordered.firstOrNull { it.chapterName == (ask ?: pick?.source) }
    val titles = listOfNotNull(entry.native, entry.romaji, entry.english).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    val found = try {
        val series = when {
            ask != null || picked == null -> null
            pick!!.url.isNotEmpty() -> SManga.create().apply {
                url = pick.url
                title = pick.title
            }
            else -> knownSeries(entry.mediaId, picked)
        }
        if (series != null) {
            val list = sourceChapters(picked!!, series)
            if (list.isEmpty()) Lookup.Nothing else Lookup.Hit(picked, series, list)
        } else {
            lookUp(
                if (picked == null) ordered else listOf(picked),
                titles,
                ask != null,
                ::sourceSearch,
                ::sourceChapters,
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Lookup.Down
    }
    val prefs = Injekt.get<UiPreferences>()
    val (source, manga) = when (found) {
        is Lookup.Ask -> return@flow emit(ChapterShelf.Choices(found.source.chapterName, found.series))
        is Lookup.Hit -> found.source to adopt(entry.mediaId, titles, found)
        Lookup.Nothing, Lookup.Down -> {
            val saved = if (ask != null) null else savedCopy(entry.mediaId, if (picked == null) ordered else listOf(picked))
            saved ?: return@flow emit(if (found == Lookup.Down) ChapterShelf.Failed else ChapterShelf.Empty)
        }
    }
    val volumesPref = prefs.chapterVolumes(entry.mediaId)
    val mapping = try {
        Injekt.get<VolumeCovers>().chapterVolumes(entry).also { volumesPref.set(saveVolumes(it)) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        readVolumes(volumesPref.get())
    }
    val downloads = Injekt.get<DownloadManager>()
    emitAll(
        combine(
            Injekt.get<ChapterRepository>().getChapterByMangaIdAsFlow(manga.id),
            downloads.queueState,
            Injekt.get<DownloadCache>().changes,
            downloads.statusFlow().map { }.onStart { emit(Unit) },
            downloads.isDownloaderRunning,
        ) { list, queue, _, _, running ->
            val saving = queue.filter {
                running && (it.status == Download.State.QUEUE || it.status == Download.State.DOWNLOADING)
            }.map { it.chapter.id }.toSet()
            val kept = list.associate { chapter ->
                chapter.id to when {
                    chapter.id in saving -> Kept.SAVING
                    downloads.isChapterDownloaded(
                        chapter.name, chapter.scanlator, chapter.url, manga.title, manga.source,
                    ) -> Kept.YES
                    else -> Kept.NO
                }
            }
            ChapterSync.changed()
            ChapterShelf.Ready(source.chapterName, manga, chapterGroups(list, mapping), kept)
        },
    )
}.flowOn(Dispatchers.IO)

data class ChapterResume(val mangaId: Long, val chapterId: Long, val number: String, val page: Int)

internal val Chapter.number: Double get() = Math.round(chapterNumber * 1000) / 1000.0

internal fun Chapter.numberText() = number.toString().removeSuffix(".0")

internal fun resumeAt(chapters: List<Chapter>, lastId: Long): Chapter? {
    val last = chapters.firstOrNull { it.id == lastId } ?: return null
    if (!last.read) return last
    return chapters.filter { it.chapterNumber > last.chapterNumber }.minByOrNull { it.chapterNumber }
}

internal fun continueChapter(all: List<Chapter>, latest: Chapter?, progress: Int): Chapter? {
    if (latest != null && !latest.read) return latest
    val partial = all.filter { !it.read && it.lastPageRead > 0 }.maxByOrNull { it.number }
    val done = all.filter { it.read }.maxOfOrNull { it.number }
    if (partial != null && partial.number > (done ?: 0.0)) return partial
    if (done == null) return all.firstOrNull { progress > 0 && it.number == progress + 1.0 }
    return all.filter { it.number > done && it.number <= kotlin.math.floor(done) + 1 }.minByOrNull { it.number }
}

internal fun resumeCopy(open: Chapter, copies: List<Chapter>): Chapter =
    copies.firstOrNull { open.chapterNumber >= 0 && it.number == open.number && it.lastPageRead == open.lastPageRead && it.read == open.read } ?: open

internal fun chapterResumeChanges(mediaId: Long, localMangaId: Long?): Flow<ChapterResume?> {
    val prefs = Injekt.get<UiPreferences>()
    return combine(
        prefs.chapterMangas(mediaId).changes(),
        prefs.chapterPick(mediaId).changes(),
        prefs.chapterTimes(mediaId).changes(),
        prefs.chapterMarks(mediaId).changes(),
        ChapterExtensions.installed,
    ) { _, _, _, _, _ -> chapterResume(mediaId, localMangaId) }
}

internal suspend fun seedMode(id: Long, local: Long?) = withIOContext {
    val store = eu.kanade.tachiyomi.data.pace.Pace.reading
    if (store.title(id).chapters == null) {
        val history = Injekt.get<HistoryRepository>()
        suspend fun latest(manga: Long) = history.getHistoryByMangaId(manga).maxOfOrNull { it.readAt?.time ?: 0 } ?: 0
        val volumes = local?.let { latest(it) } ?: 0
        val chapters = Injekt.get<UiPreferences>().chapterMangas(id).get().mapNotNull { it.toLongOrNull() }.maxOfOrNull { latest(it) } ?: 0
        store.mode(id, chapters > volumes, seed = true)
    }
}

internal suspend fun chapterResume(mediaId: Long, localMangaId: Long?): ChapterResume? = withIOContext {
    val history = Injekt.get<HistoryRepository>()
    suspend fun newest(mangaId: Long) = history.getHistoryByMangaId(mangaId).filter { (it.readAt?.time ?: 0) > 0 }.maxByOrNull { it.readAt!! }
    val prefs = Injekt.get<UiPreferences>()
    val ids = prefs.chapterMangas(mediaId).get().mapNotNull { it.toLongOrNull() }
    val last = ids.mapNotNull { id -> newest(id)?.let { id to it } }.maxByOrNull { it.second.readAt!! }
    val repository = Injekt.get<ChapterRepository>()
    val all = ids.flatMap { repository.getChapterByMangaId(it) }
    val latest = last?.let { pair -> all.firstOrNull { it.id == pair.second.chapterId } }
    val store = eu.kanade.tachiyomi.data.pace.Pace.reading
    if (latest != null && store.title(mediaId).position == null) {
        store.position(mediaId, "Ch. ${latest.numberText()} · p. ${latest.lastPageRead + 1}", seed = true)
    }
    val progress = Injekt.get<eu.kanade.tachiyomi.data.anilist.AniListLibrary>().get(mediaId)?.progress ?: 0
    val open = continueChapter(all, latest, progress) ?: return@withIOContext null
    val pick = ChapterPick.read(prefs.chapterPick(mediaId).get())
    val source = pick?.let { p -> chapterSources.firstOrNull { it.chapterName == p.source } }
    val preferred = if (source == null) null else prefs.chapterMangas(mediaId).get()
        .mapNotNull { id -> id.toLongOrNull()?.let { Injekt.get<GetManga>().await(it) } }
        .firstOrNull { it.source == source.id && it.url == pick?.url }
    val selected = if (preferred == null || preferred.id == open.mangaId) open else
        resumeCopy(open, repository.getChapterByMangaId(preferred.id))
    ChapterResume(selected.mangaId, selected.id, selected.numberText(), selected.lastPageRead.toInt() + 1)
}

internal suspend fun chaptersLastRead(): Map<Long, Long> {
    val prefs = Injekt.get<UiPreferences>()
    val history = Injekt.get<HistoryRepository>()
    return prefs.chapterTitles().get().mapNotNull { it.toLongOrNull() }.mapNotNull { mediaId ->
        prefs.chapterMangas(mediaId).get().mapNotNull { it.toLongOrNull() }
            .flatMap { history.getHistoryByMangaId(it) }
            .mapNotNull { it.readAt?.time }.maxOrNull()?.takeIf { it > 0 }?.let { mediaId to it }
    }.toMap()
}

internal fun chaptersLeft(chapters: List<Chapter>): Boolean {
    val numbered = chapters.filter { it.chapterNumber >= 0 }
    val last = numbered.filter { it.read || it.lastPageRead > 0 }.maxOfOrNull { it.number } ?: return false
    return numbered.any { !it.read && it.number >= last }
}

internal suspend fun chaptersOpen(): Set<Long> {
    val prefs = Injekt.get<UiPreferences>()
    val repository = Injekt.get<ChapterRepository>()
    return prefs.chapterTitles().get().mapNotNull { it.toLongOrNull() }.filter { mediaId ->
        chaptersLeft(prefs.chapterMangas(mediaId).get().mapNotNull { it.toLongOrNull() }.flatMap { repository.getChapterByMangaId(it) })
    }.toSet()
}

internal fun saveVolumes(mapping: Map<Double, Int>) = mapping.entries.joinToString(";") { "${it.key}=${it.value}" }

internal fun readVolumes(saved: String): Map<Double, Int> = saved.split(';').mapNotNull {
    val number = it.substringBefore('=').toDoubleOrNull() ?: return@mapNotNull null
    val volume = it.substringAfter('=', "").toIntOrNull() ?: return@mapNotNull null
    number to volume
}.toMap()

internal suspend fun knownSeries(mediaId: Long, source: HttpSource): SManga? =
    Injekt.get<UiPreferences>().chapterMangas(mediaId).get()
        .mapNotNull { id -> id.toLongOrNull()?.let { Injekt.get<GetManga>().await(it) } }
        .firstOrNull { it.source == source.id }
        ?.let { manga ->
            SManga.create().apply {
                url = manga.url
                title = manga.title
            }
        }

private suspend fun savedCopy(mediaId: Long, sources: List<HttpSource>): Pair<HttpSource, Manga>? {
    val repository = Injekt.get<ChapterRepository>()
    val mangas = Injekt.get<UiPreferences>().chapterMangas(mediaId).get()
        .mapNotNull { id -> id.toLongOrNull()?.let { Injekt.get<GetManga>().await(it) } }
    return sources.firstNotNullOfOrNull { source ->
        mangas.firstOrNull { it.source == source.id && repository.getChapterByMangaId(it.id).isNotEmpty() }
            ?.let { source to it }
    }
}

internal fun keepChapter(manga: Manga, chapter: Chapter, state: Kept) {
    val downloads = Injekt.get<DownloadManager>()
    when (state) {
        Kept.NO -> {
            downloads.getQueuedDownloadOrNull(chapter.id)?.let { downloads.cancelQueuedDownloads(listOf(it)) }
            downloads.downloadChapters(manga, listOf(chapter))
        }
        Kept.SAVING -> downloads.getQueuedDownloadOrNull(chapter.id)?.let { downloads.cancelQueuedDownloads(listOf(it)) }
        Kept.YES -> Injekt.get<SourceManager>().get(manga.source)?.let {
            downloads.deleteChapters(listOf(chapter), manga, it, ignoreCategoryExclusion = true)
        }
    }
}
