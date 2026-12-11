package chimahon.anilist

import kumahub.srs.SyncProtocol

class SeriesLinker(private val search: suspend (String) -> List<Found>) {
    class Found(val id: Long, val titles: List<String>)

    suspend fun idFor(series: String): Long? {
        val want = SyncProtocol.normaliseTitle(series).ifEmpty { return null }
        val ids = search(series).filter { f -> f.titles.any { SyncProtocol.normaliseTitle(it) == want } }.map { it.id }.distinct()
        return ids.singleOrNull()
    }
}
