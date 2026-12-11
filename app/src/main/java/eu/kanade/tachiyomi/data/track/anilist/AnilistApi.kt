package eu.kanade.tachiyomi.data.track.anilist

import android.net.Uri
import androidx.core.net.toUri
import chimahon.anilist.AniListClient
import chimahon.anilist.ALUserListItem
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.anilist.dto.ALOAuth
import eu.kanade.tachiyomi.data.track.anilist.dto.toTrack
import eu.kanade.tachiyomi.data.track.model.TrackMangaMetadata
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.util.lang.htmlDecode
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import tachiyomi.domain.track.model.Track as DomainTrack

class AnilistApi(val client: OkHttpClient, private val interceptor: AnilistInterceptor) {

    private val core = AniListClient(
        client = client,
        token = interceptor,
        userAgent = "Komikku v${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})",
        onExpired = { interceptor.anilist.markExpired() },
        httpError = { HttpException(it) },
    )

    suspend fun addLibManga(track: Track, progressVolumes: Int? = null): Track {
        track.library_id = core.addLibManga(
            mediaId = track.remote_id,
            status = track.toApiStatus(),
            progress = progressVolumes ?: track.last_chapter_read.toInt(),
            inVolumes = progressVolumes != null,
            private = track.private,
        )
        return track
    }

    suspend fun updateLibManga(track: Track, progressVolumes: Int? = null): Track {
        core.updateLibManga(
            listId = track.library_id,
            progress = progressVolumes ?: track.last_chapter_read.toInt(),
            inVolumes = progressVolumes != null,
            status = track.toApiStatus(),
            score = track.score.toInt(),
            startedAt = track.started_reading_date,
            completedAt = track.finished_reading_date,
            private = track.private,
        )
        return track
    }

    suspend fun getMangaListCollection(userId: Int): String = core.getMangaListCollection(userId)

    suspend fun browseManga(variables: JsonObject): String = core.browseManga(variables)

    suspend fun mangaRecommendations(mediaIds: List<Long>): String = core.mangaRecommendations(mediaIds)

    suspend fun mangaById(mediaId: Long): String = core.mangaById(mediaId)

    suspend fun savePlanning(mediaId: Long) = core.savePlanning(mediaId)

    suspend fun progressOf(mediaId: Long): Int? = core.progressOf(mediaId)

    suspend fun saveProgress(mediaId: Long, progress: Int) = core.saveProgress(mediaId, progress)

    suspend fun deleteLibManga(track: DomainTrack) = core.deleteLibManga(track.libraryId)

    suspend fun search(search: String): List<TrackSearch> = core.search(search).map { it.toTrack() }

    suspend fun findLibManga(track: Track, userid: Int): Track? =
        core.findLibMangaItem(track.remote_id, userid)?.toALUserManga()?.toTrack()

    suspend fun findLibMangaWithVolumes(track: Track, userid: Int): Pair<Track, Int>? =
        core.findLibMangaItem(track.remote_id, userid)
            ?.let { it: ALUserListItem -> it.toALUserManga().toTrack() to (it.progressVolumes ?: 0) }

    suspend fun getLibManga(track: Track, userId: Int): Track {
        return findLibManga(track, userId) ?: throw Exception("Could not find manga")
    }

    fun createOAuth(token: String): ALOAuth {
        return ALOAuth(token, "Bearer", System.currentTimeMillis() + 31536000000, 31536000000)
    }

    suspend fun getCurrentUser(): Triple<Int, String, String> = core.getCurrentUser()

    suspend fun getMangaMetadata(track: DomainTrack): TrackMangaMetadata {
        val media = core.getMangaMetadata(track.remoteId)
        return TrackMangaMetadata(
            remoteId = media.id,
            title = media.title.userPreferred,
            thumbnailUrl = media.coverImage.large,
            description = media.description?.htmlDecode()?.ifEmpty { null },
            authors = media.staff.edges
                .filter { "Story" in it.role }
                .mapNotNull { it.node.name() }
                .joinToString(", ")
                .ifEmpty { null },
            artists = media.staff.edges
                .filter { "Art" in it.role }
                .mapNotNull { it.node.name() }
                .joinToString(", ")
                .ifEmpty { null },
        )
    }

    suspend fun searchById(id: String): TrackSearch = core.searchById(id).toTrack()

    companion object {
        private const val CLIENT_ID = "16801"
        private const val BASE_URL = "https://anilist.co/api/v2/"

        fun mangaUrl(mediaId: Long): String = AniListClient.mangaUrl(mediaId)

        fun authUrl(): Uri = "${BASE_URL}oauth/authorize".toUri().buildUpon()
            .appendQueryParameter("client_id", CLIENT_ID)
            .appendQueryParameter("response_type", "token")
            .build()
    }
}
