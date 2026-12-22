package eu.kanade.tachiyomi.ui.reader.loader

import android.content.Context
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.domain.source.interactor.GetIncognitoState
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.data.sync.HubPlaces
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import mihon.core.archive.archiveReader
import mihon.core.archive.epubReader
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.interactor.UpdateChapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.history.interactor.UpsertHistory
import tachiyomi.domain.history.model.HistoryUpdate
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MergedMangaReference
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.i18n.MR
import tachiyomi.source.local.LocalSource
import tachiyomi.source.local.io.Format
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Date

/**
 * Loader used to retrieve the [PageLoader] for a given chapter.
 */
class ChapterLoader(
    private val context: Context,
    private val downloadManager: DownloadManager,
    private val downloadProvider: DownloadProvider,
    private val manga: Manga,
    private val source: Source,
    // SY -->
    private val sourceManager: SourceManager,
    private val readerPrefs: ReaderPreferences,
    private val mergedReferences: List<MergedMangaReference>,
    private val mergedManga: Map<Long, Manga>?,
    // SY <--
) {

    /**
     * Assigns the chapter's page loader and loads the its pages. Returns immediately if the chapter
     * is already loaded.
     */
    suspend fun loadChapter(chapter: ReaderChapter /* SY --> */, page: Int? = null/* SY <-- */) {
        if (chapterIsReady(chapter)) {
            return
        }

        chapter.state = ReaderChapter.State.Loading
        withIOContext {
            logcat { "Loading pages for ${chapter.chapter.name}" }
            try {
                val loader = getPageLoader(chapter)
                chapter.pageLoader = loader
                eu.kanade.tachiyomi.util.KumahonTiming.readerStep("page loader ${loader::class.simpleName}")

                val pages = loader.getPages()
                    .onEach { it.chapter = chapter }
                eu.kanade.tachiyomi.util.KumahonTiming.readerStep("${pages.size} pages listed")

                if (pages.isEmpty()) {
                    throw Exception(context.stringResource(MR.strings.page_list_empty_error))
                }

                // If the chapter is partially read, set the starting page to the last the user read
                // otherwise use the requested page.
                if (!chapter.chapter.read /* --> EH */ ||
                    readerPrefs
                        .preserveReadingPosition()
                        .get() ||
                    page != null // <-- EH
                ) {
                    chapter.requestedPage = /* SY --> */ page ?: /* SY <-- */ chapter.chapter.last_page_read
                }

                chapter.state = ReaderChapter.State.Loaded(pages)
            } catch (e: Throwable) {
                chapter.state = ReaderChapter.State.Error(e)
                throw e
            }
        }
    }

    suspend fun applyHub(chapter: ReaderChapter) = HubPlaces.attempt {
        val id = chapter.chapter.id
        val pages = chapter.pages?.size
        if (id == null || pages == null || manga.source != LocalSource.ID || chapter.chapter.read) return@attempt
        val local = HubPlaces.readAt(manga.id)[id] ?: 0L
        val hit = HubPlaces.find(manga.title, HubPlaces.anilistId(manga.id), chapter.chapter.chapter_number, pages, local) ?: return@attempt
        chapter.fromHub = hit.page.takeIf { it != chapter.requestedPage }
        chapter.chapter.last_page_read = hit.page
        chapter.requestedPage = hit.page
        if (Injekt.get<GetIncognitoState>().await(manga.source)) return@attempt
        HubPlaces.claim(hit)
        Injekt.get<UpdateChapter>().await(ChapterUpdate(id = id, lastPageRead = hit.page.toLong()))
        Injekt.get<UpsertHistory>().await(HistoryUpdate(id, Date(hit.at), 0))
    }

    /**
     * Checks [chapter] to be loaded based on present pages and loader in addition to state.
     */
    private fun chapterIsReady(chapter: ReaderChapter): Boolean {
        return chapter.state is ReaderChapter.State.Loaded && chapter.pageLoader != null
    }

    /**
     * Returns the page loader to use for this [chapter].
     */
    private fun getPageLoader(chapter: ReaderChapter): PageLoader {
        val dbChapter = chapter.chapter
        // lazy: a local volume never needs this download-folder scan (part of the ~0.2-0.45 s before the pages)
        val isDownloaded by lazy {
            downloadManager.isChapterDownloaded(
            chapterName = dbChapter.name,
            chapterScanlator = dbChapter.scanlator,
            chapterUrl = dbChapter.url,
            // SY -->
            mangaTitle = manga.ogTitle,
            // SY <--
            sourceId = manga.source,
            skipCache = true,
        )
        }
        return when {
            source !is LocalSource && isDownloaded -> DownloadPageLoader(
                chapter,
                manga,
                source,
                downloadManager,
                downloadProvider,
            )
            source is LocalSource -> source.getFormat(chapter.chapter).let { format ->
                eu.kanade.tachiyomi.util.KumahonTiming.readerStep("volume file found")
                when (format) {
                    is Format.Directory -> DirectoryPageLoader(format.file)
                    is Format.Archive -> {
                        if (format.file.length() == 0L) error(EMPTY_VOLUME)
                        val archive = format.file.archiveReader(context)
                        eu.kanade.tachiyomi.util.KumahonTiming.readerStep("archive opened")
                        ArchivePageLoader(archive, format.file)
                    }
                    is Format.Epub -> {
                        if (format.file.length() == 0L) error(EMPTY_VOLUME)
                        EpubPageLoader(format.file.epubReader(context))
                    }
                }
            }
            source is HttpSource -> HttpPageLoader(chapter, source)
            source is StubSource -> error(context.stringResource(MR.strings.source_not_installed, source.toString()))
            else -> error(context.stringResource(MR.strings.loader_not_implemented_error))
        }
    }

    private companion object {
        const val EMPTY_VOLUME = "This volume's file is empty (0 bytes). Delete it and download it again."
    }
}
