package eu.kanade.tachiyomi.data.sync

import android.app.Application
import chimahon.srs.Cards
import chimahon.srs.Places
import eu.kanade.tachiyomi.data.track.TrackerManager
import kotlinx.coroutines.CancellationException
import kumahub.srs.SyncProtocol
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.track.interactor.GetTracks
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

object HubPlaces {
    class Hit(val key: String, val vol: Double, val at: Long, val page: Int)

    suspend fun anilistId(mangaId: Long): Long? =
        Injekt.get<GetTracks>().await(mangaId).firstOrNull { it.trackerId == TrackerManager.ANILIST }?.remoteId

    fun find(title: String, anilistId: Long?, number: Float, pages: Int?, localAt: Long): Hit? {
        val received = Cards.received(Injekt.get<Application>())
        val key = SyncProtocol.itemKey(anilistId, title) ?: return null
        val hub = received.of(key) ?: return null
        val vol = number.toDouble()
        val page = Places.fromHub(hub, vol, pages, localAt) ?: return null
        val at = SyncProtocol.toMs(hub.optLong("at"))
        return if (at > received.applied(key, vol)) Hit(key, vol, at, page) else null
    }

    fun claim(hit: Hit) = Cards.received(Injekt.get<Application>()).claim(hit.key, hit.vol, hit.at)

    suspend fun readAt(mangaId: Long): Map<Long, Long> =
        Injekt.get<HistoryRepository>().getHistoryByMangaId(mangaId).mapNotNull { h -> h.readAt?.let { h.chapterId to it.time } }.toMap()

    suspend fun attempt(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logcat { "hub place not applied: $e" }
        }
    }
}
