package eu.kanade.tachiyomi.data.track

import eu.kanade.tachiyomi.data.track.anilist.Anilist

// Trim: only AniList (+ MangaDex's MDList login) are left; other trackers were removed
class TrackerManager {

    companion object {
        const val ANILIST = 2L

    }

    val aniList = Anilist(ANILIST)

    private val mangaTrackers: List<BaseTracker> = listOf(aniList)

    private val animeTrackers: List<BaseTracker> = listOf(aniList)

    val trackers =
        (mangaTrackers + animeTrackers).distinctBy { it.id }

    fun loggedInTrackers() = mangaTrackers.filter { it.isLoggedIn }

    fun get(id: Long) = trackers.find { it.id == id }

    fun getAll(ids: Set<Long>) = trackers.filter { it.id in ids }
}
