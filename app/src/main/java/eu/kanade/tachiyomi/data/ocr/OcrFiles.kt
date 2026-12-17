package eu.kanade.tachiyomi.data.ocr

import android.content.Context
import android.text.format.Formatter
import chimahon.ocr.OcrFile
import chimahon.ocr.OcrFileData
import chimahon.ocr.OcrPageData
import chimahon.ocr.OcrTextBlock
import chimahon.volume.PageNames
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.source.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.source.local.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

private const val CURRENT_VERSION = 2
private const val INTERNAL_OCR_DIR = "ocr_cache"
private const val MEMO_MAX_VOLUMES = 4

class OcrFiles(
    private val context: Context,
    private val json: Json,
    private val downloadManager: DownloadManager = Injekt.get(),
    private val downloadProvider: DownloadProvider = Injekt.get(),
    downloadCache: DownloadCache = Injekt.get(),
    invalidationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val pageNames: (UniFile) -> List<String> = { it.pageNames(context) },
    private val localSourceDir: () -> UniFile? = { Injekt.get<StorageManager>().getLocalSourceDirectory() },
    private val onDropped: (Chapter) -> Unit = { c ->
        invalidationScope.launch {
            Injekt.get<ChapterRepository>().update(ChapterUpdate(id = c.id, isOcrReady = false))
        }
    },
) {
    private val mutex = Mutex()
    private val unreadable = HashSet<String>()

    private data class VolumeKey(val sourceId: Long, val mangaId: Long, val chapterId: Long)

    private class DownloadedVolume(val identity: String, val ocrFile: OcrFile, val file: UniFile)

    private class Memo(
        val downloaded: DownloadedVolume?,
        val isDownloaded: Boolean,
        val downloadData: OcrFileData?,
        val internalData: OcrFileData?,
    )

    private val memo = object : LinkedHashMap<VolumeKey, Memo>(MEMO_MAX_VOLUMES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<VolumeKey, Memo>): Boolean =
            size > MEMO_MAX_VOLUMES
    }

    init {
        downloadCache.changes
            .onEach { mutex.withLock { memo.clear(); unreadable.clear() } }
            .launchIn(invalidationScope)
    }

    private fun keyOf(manga: Manga, chapter: Chapter, source: Source) =
        VolumeKey(sourceId = source.id, mangaId = manga.id, chapterId = chapter.id)

    private fun volumeFile(manga: Manga, chapter: Chapter, source: Source): UniFile? {
        if (source.isLocal()) {
            val parts = chapter.url.split('/', limit = 2)
            if (parts.size == 2) localSourceDir()?.findFile(parts[0])?.findFile(parts[1])?.let { return it }
        }
        return downloadProvider.findChapterDir(
            chapter.name,
            chapter.scanlator,
            chapter.url,
            manga.ogTitle,
            source,
        )
    }

    private fun downloadedVolume(volume: UniFile?): DownloadedVolume? {
        if (volume == null) return null
        val storage = volumeOcrStorage(volume) ?: run {
            logcat(LogPriority.WARN) { "OcrFile: unknown volume format: ${volume.name}" }
            return null
        }
        return DownloadedVolume(volume.filePath ?: volume.uri.toString(), OcrFile(storage, json), volume)
    }

    private fun loadChecked(ocr: OcrFile, volume: UniFile?, chapter: Chapter): OcrFileData? {
        val data = ocr.load() ?: return null
        if (data.order >= OcrFile.PAGE_ORDER) return data
        if (volume == null || volume.name?.endsWith(".epub", ignoreCase = true) == true) return data
        val key = volume.filePath ?: volume.uri.toString()
        if (key in unreadable) return data
        val names = runCatching { pageNames(volume) }.getOrNull()
        if (names.isNullOrEmpty()) {
            if (names == null) unreadable += key
            return data
        }
        if (data.pages.isNotEmpty() && PageNames.coverMovesFirst(names)) {
            ocr.delete()
            onDropped(chapter)
            return OcrFile.EMPTY
        }
        return ocr.stamp(data)
    }

    private fun DownloadedVolume.loadChecked(chapter: Chapter) = loadChecked(ocrFile, file, chapter)

    private fun internalChecked(manga: Manga, chapter: Chapter, source: Source, volume: UniFile?) =
        loadChecked(internalOcrFile(manga, chapter, source), volume, chapter)

    private fun internalOcrFile(manga: Manga, chapter: Chapter, source: Source) = OcrFile(
        InternalOcrStorage(File(File(File(internalDir(), source.id.toString()), manga.id.toString()), "${chapter.id}.json")),
        json,
    )

    private fun isDownloaded(manga: Manga, chapter: Chapter, source: Source) = downloadManager.isChapterDownloaded(
        chapterName = chapter.name,
        chapterScanlator = chapter.scanlator,
        chapterUrl = chapter.url,
        mangaTitle = manga.ogTitle,
        sourceId = source.id,
    )

    private fun internalDir() = File(context.filesDir, INTERNAL_OCR_DIR).apply { mkdirs() }

    private fun readLocked(manga: Manga, chapter: Chapter, source: Source): Memo {
        val volume = volumeFile(manga, chapter, source)
        val downloaded = downloadedVolume(volume)
        val isDownloaded = isDownloaded(manga, chapter, source)
        val downloadData = if (downloaded != null && isDownloaded) downloaded.loadChecked(chapter) else OcrFile.EMPTY
        return Memo(downloaded, isDownloaded, downloadData, internalChecked(manga, chapter, source, volume))
    }

    private fun memoLocked(manga: Manga, chapter: Chapter, source: Source): Memo =
        memo.getOrPut(keyOf(manga, chapter, source)) { readLocked(manga, chapter, source) }

    suspend fun savePage(
        manga: Manga,
        chapter: Chapter,
        source: Source,
        pageIndex: Int,
        blocks: List<OcrTextBlock>,
        language: String,
        engine: String = "",
    ) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val key = keyOf(manga, chapter, source)
            val old = memo[key]
            val volume = volumeFile(manga, chapter, source)
            val downloaded = downloadedVolume(volume)
            val isDownloaded = isDownloaded(manga, chapter, source)
            val page = OcrPageData(blocks = blocks, language = language, version = CURRENT_VERSION, engine = engine)

            try {
                if (isDownloaded && downloaded != null) {
                    val known = old?.takeIf { it.isDownloaded && it.downloaded?.identity == downloaded.identity }
                        ?.downloadData ?: downloaded.loadChecked(chapter)
                    val written = downloaded.ocrFile.savePage(pageIndex, page, known)
                    refreshAfterSave(key, old, written) { prev, data -> Memo(downloaded, isDownloaded, data, prev.internalData) }
                } else {
                    val written = internalOcrFile(manga, chapter, source).savePage(pageIndex, page, old?.internalData ?: internalChecked(manga, chapter, source, volume))
                    refreshAfterSave(key, old, written) { prev, data ->
                        val downloadStillValid = prev.isDownloaded == isDownloaded &&
                            prev.downloaded?.identity == downloaded?.identity
                        Memo(
                            downloaded,
                            isDownloaded,
                            if (downloadStillValid) prev.downloadData else OcrFile.EMPTY,
                            data,
                        )
                    }
                }
            } catch (e: Exception) {
                memo.remove(key)
                throw e
            }
        }
    }

    private inline fun refreshAfterSave(
        key: VolumeKey,
        old: Memo?,
        written: OcrFileData?,
        build: (Memo, OcrFileData) -> Memo,
    ) {
        if (written == null) {
            memo.remove(key)
            return
        }
        if (old == null) return
        memo[key] = build(old, written)
    }

    suspend fun loadPage(
        manga: Manga,
        chapter: Chapter,
        source: Source,
        pageIndex: Int,
    ): List<OcrTextBlock>? = loadPageData(manga, chapter, source, pageIndex)?.blocks

    suspend fun loadPageData(
        manga: Manga,
        chapter: Chapter,
        source: Source,
        pageIndex: Int,
    ): OcrPageData? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val m = memoLocked(manga, chapter, source)
            m.downloadData?.pages?.get(pageIndex) ?: m.internalData?.pages?.get(pageIndex)
        }
    }

    suspend fun pageIndexesOnDisk(
        manga: Manga,
        chapter: Chapter,
        source: Source,
    ): Set<Int> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val fresh = readLocked(manga, chapter, source)
            memo[keyOf(manga, chapter, source)] = fresh
            buildSet {
                fresh.downloadData?.pages?.keys?.let(::addAll)
                fresh.internalData?.pages?.keys?.let(::addAll)
            }
        }
    }

    suspend fun deleteForChapter(
        manga: Manga,
        chapter: Chapter,
        source: Source,
    ) = withContext(Dispatchers.IO) {
        mutex.withLock {
            memo.remove(keyOf(manga, chapter, source))
            if (isDownloaded(manga, chapter, source)) {
                downloadedVolume(volumeFile(manga, chapter, source))?.ocrFile?.delete()
            }
            internalOcrFile(manga, chapter, source).delete()
        }
    }

    suspend fun deleteForManga(
        manga: Manga,
        source: Source,
    ) = withContext(Dispatchers.IO) {
        mutex.withLock {
            memo.keys.removeAll { it.sourceId == source.id && it.mangaId == manga.id }
            downloadProvider.findMangaDir(manga.ogTitle, source)?.listFiles()?.forEach { volume ->
                volumeOcrStorage(volume)?.delete()
            }
            File(File(internalDir(), source.id.toString()), manga.id.toString()).deleteRecursively()
        }
    }

    suspend fun getReadableSize(): String = withContext(Dispatchers.IO) {
        Formatter.formatFileSize(context, internalDir().walkTopDown().filter { it.isFile }.sumOf { it.length() })
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        mutex.withLock {
            memo.clear()
            internalDir().deleteRecursively()
        }
    }
}
