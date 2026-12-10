package eu.kanade.tachiyomi.source.online

import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SManga
import exh.metadata.metadata.RaisedSearchMetadata
import exh.metadata.metadata.base.FlatMetadata
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.reflect.KClass

/**
 * LEWD!
 */
interface MetadataSource<M : RaisedSearchMetadata, I> : Source {
    interface GetMangaId {
        suspend fun awaitId(url: String, sourceId: Long): Long?
    }
    interface InsertFlatMetadata {
        suspend fun await(metadata: RaisedSearchMetadata)
    }
    interface GetFlatMetadataById {
        suspend fun await(id: Long): FlatMetadata?
    }
    val getMangaId: GetMangaId get() = Injekt.get()
    val insertFlatMetadata: InsertFlatMetadata get() = Injekt.get()
    val getFlatMetadataById: GetFlatMetadataById get() = Injekt.get()

    /**
     * The class of the metadata used by this source
     */
    val metaClass: KClass<M>

    /**
     * Parse the supplied input into the supplied metadata object
     */
    suspend fun parseIntoMetadata(metadata: M, input: I)

    /**
     * Use reflection to create a new instance of metadata
     */
    fun newMetaInstance(): M

    suspend fun parseToManga(manga: SManga, input: I): SManga {
        val mangaId = manga.id()
        val metadata = if (mangaId != null) {
            val flatMetadata = getFlatMetadataById.await(mangaId)
            flatMetadata?.raise(metaClass) ?: newMetaInstance()
        } else {
            newMetaInstance()
        }

        parseIntoMetadata(metadata, input)
        if (mangaId != null) {
            metadata.mangaId = mangaId
            insertFlatMetadata.await(metadata)
        }

        return metadata.createMangaInfo(manga)
    }

    suspend fun fetchOrLoadMetadata(mangaId: Long?, inputProducer: suspend () -> I): M {
        val meta = if (mangaId != null) {
            val flatMetadata = getFlatMetadataById.await(mangaId)
            flatMetadata?.raise(metaClass)
        } else {
            null
        }

        return meta ?: inputProducer().let { input ->
            val newMeta = newMetaInstance()
            parseIntoMetadata(newMeta, input)
            if (mangaId != null) {
                newMeta.mangaId = mangaId
                insertFlatMetadata.await(newMeta)
            }
            newMeta
        }
    }

    suspend fun SManga.id() = getMangaId.awaitId(url, id)
}
