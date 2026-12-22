package mihon.feature.stats.sync

import android.app.Application
import eu.kanade.tachiyomi.data.track.TrackerManager
import kotlinx.coroutines.runBlocking
import kumahub.stats.ReadingSessions.Session
import logcat.LogPriority
import mihon.feature.stats.rollup.ImmersionRollupJob
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.immersion.model.ImmersionTitle
import tachiyomi.domain.immersion.model.ImmersionTitleIdentityAdapter
import tachiyomi.domain.immersion.model.LanguageTag
import tachiyomi.domain.immersion.model.MediaKind
import tachiyomi.domain.immersion.model.TitleId
import tachiyomi.domain.immersion.repository.ImmersionPeerSessionRepository
import tachiyomi.domain.immersion.repository.OwnReadingSession
import tachiyomi.domain.immersion.repository.PeerReadingSession
import tachiyomi.domain.immersion.service.ImmersionStatsPreferences
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.track.repository.TrackRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Locale
import java.util.UUID

object PeerReadingSessions {

    data class LibraryTitle(val mangaId: Long, val title: String)

    class Library(
        val byAnilist: Map<Long, LibraryTitle>,
        val byName: Map<String, LibraryTitle>,
    )

    fun wire(
        device: String,
        rows: List<OwnReadingSession>,
        volume: (String?) -> String,
        media: (Long?) -> Long?,
    ): List<Session> {
        val starts = HashSet<Long>()
        return rows.map { row ->
            var start = row.startedAt
            while (!starts.add(start)) start++
            Session(
                device = device,
                start = start,
                end = maxOf(start, row.endedAt),
                ms = row.activeMs,
                chars = row.characters.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
                pages = row.pages.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
                title = row.title,
                volume = volume(row.chapterId),
                media = media(row.libraryId),
            )
        }
    }

    fun peer(session: Session) = PeerReadingSession(
        key = session.id,
        device = session.device,
        startedAt = session.start,
        endedAt = session.end,
        activeMs = session.ms,
        characters = session.chars.toLong(),
        pages = session.pages,
        volume = session.volume,
    )

    fun titleOf(session: Session, library: Library): ImmersionTitle {
        val name = normalized(session.title)
        val hit = session.media?.let(library.byAnilist::get) ?: library.byName[name]
        if (hit != null) {
            val identity = ImmersionTitleIdentityAdapter.manga(hit.mangaId, "")
            return ImmersionTitle(
                id = identity.id,
                mediaKind = identity.mediaKind,
                sourceKey = identity.sourceKey,
                profileId = identity.profileId,
                languageTag = LanguageTag("ja"),
                displayTitle = hit.title.ifBlank { session.title.ifBlank { "Manga ${hit.mangaId}" } },
                libraryId = identity.libraryId,
                mediaId = identity.mediaId,
                createdAtEpochMillis = session.start,
                updatedAtEpochMillis = session.start,
            )
        }
        val key = session.media?.let { "anilist:$it" } ?: name.ifEmpty { "untitled" }
        return ImmersionTitle(
            id = TitleId(UUID.nameUUIDFromBytes("immersion-title-peer\u0000$key".toByteArray(Charsets.UTF_8)).toString()),
            mediaKind = MediaKind.MANGA,
            sourceKey = "peer:$key",
            languageTag = LanguageTag("ja"),
            displayTitle = session.title.trim().ifEmpty { "Untitled" },
            createdAtEpochMillis = session.start,
            updatedAtEpochMillis = session.start,
        )
    }

    fun normalized(title: String): String = title.trim().lowercase(Locale.ROOT)

    fun install(app: Application) {
        chimahon.srs.Cards.sessionsOut = { device -> runBlocking { own(device) } }
        chimahon.srs.Cards.sessionsIn = { sessions -> runBlocking { take(app, sessions) } }
    }

    suspend fun own(device: String): List<Session> {
        val rows = Injekt.get<ImmersionPeerSessionRepository>().ownMangaSessions()
        val chapters = Injekt.get<ChapterRepository>()
        val anilist = Injekt.get<TrackRepository>().getTracks()
            .filter { it.trackerId == TrackerManager.ANILIST && it.remoteId > 0 }
            .associate { it.mangaId to it.remoteId }
        val names = HashMap<String, String>()
        for (id in rows.mapNotNullTo(HashSet()) { it.chapterId }) {
            names[id] = id.toLongOrNull()?.let { chapters.getChapterById(it)?.name }?.trim()?.take(VOLUME_LABEL_MAX).orEmpty()
        }
        return wire(device, rows, { id -> id?.let(names::get).orEmpty() }, { id -> id?.let { anilist[it] ?: eu.kanade.tachiyomi.ui.glass.title.chapterMedia(it) } })
    }

    suspend fun take(app: Application, sessions: List<Session>): Int {
        if (sessions.isEmpty() || !Injekt.get<ImmersionStatsPreferences>().captureEnabled().get()) return 0
        val repository = Injekt.get<ImmersionPeerSessionRepository>()
        val library = library()
        var added = 0
        for (session in sessions) {
            runCatching { repository.importPeerSession(titleOf(session, library), peer(session)) }
                .onSuccess { if (it) added++ }
                .onFailure { e -> logcat(LogPriority.WARN, e) { "peer session ${session.id} not imported" } }
        }
        logcat { "peer sessions: ${sessions.size} received, $added new" }
        if (added > 0) ImmersionRollupJob.start(app)
        return added
    }

    private suspend fun library(): Library {
        val mangas = Injekt.get<MangaRepository>()
        val favorites = mangas.getFavorites().map { LibraryTitle(it.id, it.title) }
        val byId = favorites.associateBy { it.mangaId }
        val byAnilist = Injekt.get<TrackRepository>().getTracks()
            .filter { it.trackerId == TrackerManager.ANILIST && it.remoteId > 0 }
            .mapNotNull { track ->
                val title = byId[track.mangaId]
                    ?: runCatching { mangas.getMangaById(track.mangaId) }.getOrNull()?.let { LibraryTitle(it.id, it.title) }
                title?.let { track.remoteId to it }
            }
            .toMap()
        return Library(byAnilist, favorites.associateBy { normalized(it.title) })
    }

    private const val VOLUME_LABEL_MAX = 60
}
