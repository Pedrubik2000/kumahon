package chimahon.anilist

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class AniListLibraryTag(val name: String, val rank: Int = 0, val spoiler: Boolean = false)

@Serializable
data class AniListLibraryEntry(
    val mediaId: Long,
    val status: String,
    val progress: Int = 0,
    val progressVolumes: Int = 0,
    val score: Int = 0,
    val updatedAt: Long = 0,
    val native: String? = null,
    val romaji: String? = null,
    val english: String? = null,
    val cover: String? = null,
    val coverLarge: String? = null,
    val banner: String? = null,
    val volumes: Int? = null,
    val chapters: Int? = null,
    val mediaStatus: String? = null,
    val format: String? = null,
    val genres: List<String> = emptyList(),
    val tags: List<AniListLibraryTag> = emptyList(),
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val year: Int? = null,
) {
    val ongoing: Boolean get() = mediaStatus == "RELEASING" || mediaStatus == "HIATUS"

    val published: String? get() = if (ongoing) "RELEASING" else mediaStatus

    val titles: List<String> get() = listOfNotNull(native, romaji, english)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        const val NOVEL = "NOVEL"

        fun parseList(body: String): List<AniListLibraryEntry> =
            json.decodeFromString<ListResponse>(body).data.collection.lists
                .filterNot { it.isCustomList }
                .flatMap { it.entries }
                .filterNot { it.media.format == NOVEL }
                .distinctBy { it.media.id }
                .map { e ->
                    val m = e.media
                    AniListLibraryEntry(
                        mediaId = m.id,
                        status = e.status,
                        progress = e.progress ?: 0,
                        progressVolumes = e.progressVolumes ?: 0,
                        score = e.score?.toInt() ?: 0,
                        updatedAt = e.updatedAt ?: 0,
                        native = m.title?.native,
                        romaji = m.title?.romaji,
                        english = m.title?.english,
                        cover = m.coverImage?.large,
                        coverLarge = m.coverImage?.extraLarge,
                        banner = m.bannerImage,
                        volumes = m.volumes,
                        chapters = m.chapters,
                        mediaStatus = m.status,
                        format = m.format,
                        genres = m.genres.orEmpty(),
                        tags = m.tags.orEmpty().map {
                            AniListLibraryTag(it.name, it.rank ?: 0, it.isMediaSpoiler == true || it.isGeneralSpoiler == true)
                        },
                        averageScore = m.averageScore,
                        popularity = m.popularity,
                        year = m.startDate?.year,
                    )
                }
    }
}

@Serializable
private class ListResponse(val data: ListData)

@Serializable
private class ListData(@SerialName("MediaListCollection") val collection: ListCollection)

@Serializable
private class ListCollection(val lists: List<ListGroup> = emptyList())

@Serializable
private class ListGroup(val isCustomList: Boolean = false, val entries: List<ListEntry> = emptyList())

@Serializable
private class ListEntry(
    val status: String,
    val progress: Int? = null,
    val progressVolumes: Int? = null,
    val score: Double? = null,
    val updatedAt: Long? = null,
    val media: ListMedia,
)

@Serializable
private class ListMedia(
    val id: Long,
    val title: ListTitle? = null,
    val coverImage: ListCover? = null,
    val bannerImage: String? = null,
    val volumes: Int? = null,
    val chapters: Int? = null,
    val status: String? = null,
    val format: String? = null,
    val genres: List<String>? = null,
    val tags: List<ListTag>? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: ListDate? = null,
)

@Serializable
private class ListTitle(val native: String? = null, val romaji: String? = null, val english: String? = null)

@Serializable
private class ListCover(val large: String? = null, val extraLarge: String? = null)

@Serializable
private class ListTag(
    val name: String,
    val rank: Int? = null,
    val isMediaSpoiler: Boolean? = null,
    val isGeneralSpoiler: Boolean? = null,
)

@Serializable
private class ListDate(val year: Int? = null)
