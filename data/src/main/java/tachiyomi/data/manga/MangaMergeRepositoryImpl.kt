package tachiyomi.data.manga

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MergeMangaSettingsUpdate
import tachiyomi.domain.manga.model.MergedMangaReference
import tachiyomi.domain.manga.repository.MangaMergeRepository

/**
 * Trim 4: merged manga are gone. The merged table stays (no schema change) but is no longer read or written:
 * every read is empty and every write is a no-op, so no screen, job or backup sees a merge. Deletes still work.
 */
class MangaMergeRepositoryImpl(
    private val handler: DatabaseHandler,
) : MangaMergeRepository {

    override suspend fun getMergedManga(): List<Manga> = emptyList()

    override suspend fun subscribeMergedManga(): Flow<List<Manga>> = flowOf(emptyList())

    override suspend fun getMergedMangaById(id: Long): List<Manga> = emptyList()

    override suspend fun subscribeMergedMangaById(id: Long): Flow<List<Manga>> = flowOf(emptyList())

    override suspend fun getReferencesById(id: Long): List<MergedMangaReference> = emptyList()

    override suspend fun subscribeReferencesById(id: Long): Flow<List<MergedMangaReference>> = flowOf(emptyList())

    override suspend fun updateSettings(update: MergeMangaSettingsUpdate): Boolean = true

    override suspend fun updateAllSettings(values: List<MergeMangaSettingsUpdate>): Boolean = true

    override suspend fun insert(reference: MergedMangaReference): Long? = null

    override suspend fun insertAll(references: List<MergedMangaReference>) = Unit

    override suspend fun deleteById(id: Long) {
        handler.await { mergedQueries.deleteById(id) }
    }

    override suspend fun deleteByMergeId(mergeId: Long) {
        handler.await { mergedQueries.deleteByMergeId(mergeId) }
    }

    override suspend fun getMergeMangaForDownloading(mergeId: Long): List<Manga> = emptyList()
}
