package eu.kanade.tachiyomi.ui.stats

import android.content.Context
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.immersion.model.AnalyticsSourceOccurrence
import tachiyomi.domain.immersion.model.SourceKind
import tachiyomi.domain.immersion.model.parseCanonicalSourceLocator
import tachiyomi.domain.manga.interactor.GetManga
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

object StatsSourceNavigator {
    suspend fun open(context: Context, occurrence: AnalyticsSourceOccurrence): Boolean {
        val destination = withIOContext { resolve(context, occurrence) } ?: return false
        when (destination) {
            is Destination.Manga -> context.startActivity(
                ReaderActivity.newIntent(
                    context = context,
                    mangaId = destination.mangaId,
                    chapterId = destination.chapterId,
                    page = destination.pageIndex,
                ),
            )
            is Destination.Video -> return false // Trim: no video player any more
        }
        return true
    }

    private suspend fun resolve(
        context: Context,
        occurrence: AnalyticsSourceOccurrence,
    ): Destination? {
        val locator = parseCanonicalSourceLocator(occurrence.canonicalLocator) ?: return null
        if (locator.sourceKind != occurrence.sourceKind) return null
        return when (locator.sourceKind) {
            SourceKind.NOVEL_RANGE -> null // Trim 3: no novel reader
            SourceKind.MANGA_PAGE,
            SourceKind.MANGA_OCR_BLOCK,
            -> {
                val mangaId = locator.parts.getOrNull(0)?.toLongOrNull() ?: return null
                val chapterId = locator.parts.getOrNull(1)?.toLongOrNull() ?: return null
                val pageIndex = locator.parts.getOrNull(2)?.toIntOrNull()?.takeIf { it >= 0 } ?: return null
                val manga = Injekt.get<GetManga>().await(mangaId) ?: return null
                val chapter = Injekt.get<GetChapter>().await(chapterId) ?: return null
                if (chapter.mangaId != manga.id) return null
                Destination.Manga(manga.id, chapter.id, pageIndex)
            }
            SourceKind.SUBTITLE_CUE,
            SourceKind.VIDEO_OCR_REGION,
            -> null // Trim: no video player any more
        }
    }

    private sealed interface Destination {
        data class Manga(
            val mangaId: Long,
            val chapterId: Long,
            val pageIndex: Int,
        ) : Destination

        data class Video(
            val animeId: Long,
            val episodeId: Long,
            val positionMillis: Long,
        ) : Destination
    }
}
