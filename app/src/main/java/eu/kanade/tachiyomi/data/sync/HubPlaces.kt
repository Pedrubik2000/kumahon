package eu.kanade.tachiyomi.data.sync

import android.app.Application
import chimahon.srs.Cards
import chimahon.srs.Places
import eu.kanade.tachiyomi.data.track.TrackerManager
import kumahub.srs.SyncProtocol
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.track.interactor.GetTracks
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

object HubPlaces {
    suspend fun anilistId(mangaId: Long): Long? =
        Injekt.get<GetTracks>().await(mangaId).firstOrNull { it.trackerId == TrackerManager.ANILIST }?.remoteId

    fun page(title: String, anilistId: Long?, number: Double, pages: Int?, localAt: Long): Int? =
        Places.fromHub(Cards.received(Injekt.get<Application>()).of(SyncProtocol.itemKey(anilistId, title)), number, pages, localAt)

    fun at(title: String, anilistId: Long?): Long =
        Cards.received(Injekt.get<Application>()).of(SyncProtocol.itemKey(anilistId, title))?.optLong("at") ?: 0L

    suspend fun readAt(mangaId: Long): Map<Long, Long> =
        Injekt.get<HistoryRepository>().getHistoryByMangaId(mangaId).mapNotNull { h -> h.readAt?.let { h.chapterId to it.time } }.toMap()
}
