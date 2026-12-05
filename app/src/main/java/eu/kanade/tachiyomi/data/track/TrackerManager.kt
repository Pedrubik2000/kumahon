package eu.kanade.tachiyomi.data.track

import eu.kanade.tachiyomi.data.track.anilist.Anilist
import eu.kanade.tachiyomi.data.track.mdlist.MdList
import kotlinx.coroutines.flow.combine

// Trim: only AniList (+ MangaDex's MDList login) are left; other trackers were removed
class TrackerManager {

    companion object {
        const val ANILIST = 2L

        // SY --> Mangadex from Neko
        const val MDLIST = 60L
        // SY <--
    }

    val mdList = MdList(MDLIST)

    val aniList = Anilist(ANILIST)

    private val mangaTrackers: List<BaseTracker> = listOf(mdList, aniList)

    private val animeTrackers: List<BaseTracker> = listOf(aniList)

    val trackers =
        (mangaTrackers + animeTrackers).distinctBy { it.id }

    fun loggedInTrackers() = mangaTrackers.filter { it.isLoggedIn }

    fun loggedInTrackersFlow() = combine(mangaTrackers.map { it.isLoggedInFlow }) {
        it.mapIndexedNotNull { index, isLoggedIn ->
            if (isLoggedIn) mangaTrackers[index] else null
        }
    }

    fun loggedInAnimeTrackers() = animeTrackers.filter { it.isLoggedIn }

    fun loggedInAnimeTrackersFlow() = combine(animeTrackers.map { it.isLoggedInFlow }) {
        it.mapIndexedNotNull { index, isLoggedIn ->
            if (isLoggedIn) animeTrackers[index] else null
        }
    }

    fun get(id: Long) = trackers.find { it.id == id }

    fun getAll(ids: Set<Long>) = trackers.filter { it.id in ids }
}
