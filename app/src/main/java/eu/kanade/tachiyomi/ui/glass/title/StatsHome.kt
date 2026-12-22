package eu.kanade.tachiyomi.ui.glass.title

import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.data.track.TrackerManager
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.track.repository.TrackRepository
import tachiyomi.source.local.LocalSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

data class StatsHome(val mangaId: Long, val title: String)

fun chapterMedia(mangaId: Long): Long? =
    Injekt.get<UiPreferences>().chapterTitle(mangaId).get().lineSequence().first().toLongOrNull()

internal fun statsHomeId(own: Long, linked: Long?, copies: List<Long>): Long = linked ?: copies.minOrNull() ?: own

suspend fun statsHome(mangaId: Long, title: String): StatsHome {
    val prefs = Injekt.get<UiPreferences>()
    val saved = prefs.chapterTitle(mangaId).get().lines()
    val mediaId = saved.first().toLongOrNull() ?: return StatsHome(mangaId, title)
    val linked = Injekt.get<TrackRepository>().getTracks()
        .filter { it.trackerId == TrackerManager.ANILIST && it.remoteId == mediaId }
        .mapNotNull { Injekt.get<GetManga>().await(it.mangaId) }
        .filter { it.source == LocalSource.ID }
        .minByOrNull { it.id }
    val home = statsHomeId(mangaId, linked?.id, prefs.chapterMangas(mediaId).get().mapNotNull { it.toLongOrNull() })
    return StatsHome(home, linked?.title ?: saved.getOrNull(1)?.takeIf { it.isNotBlank() } ?: title)
}
