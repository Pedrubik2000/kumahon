package tachiyomi.domain.immersion.repository

import tachiyomi.domain.immersion.model.ImmersionTitle

data class OwnReadingSession(
    val id: String,
    val startedAt: Long,
    val endedAt: Long,
    val activeMs: Long,
    val characters: Long,
    val pages: Long,
    val title: String,
    val libraryId: Long?,
    val chapterId: String?,
)

data class PeerReadingSession(
    val key: String,
    val device: String,
    val startedAt: Long,
    val endedAt: Long,
    val activeMs: Long,
    val characters: Long,
    val pages: Int,
    val volume: String,
)

interface ImmersionPeerSessionRepository {
    suspend fun ownMangaSessions(): List<OwnReadingSession>

    suspend fun importPeerSession(title: ImmersionTitle, session: PeerReadingSession): Boolean
}
