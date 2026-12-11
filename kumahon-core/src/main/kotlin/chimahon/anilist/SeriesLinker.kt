package chimahon.anilist

import kumahub.srs.SyncProtocol
import java.text.Normalizer

class SeriesLinker(private val search: suspend (String) -> List<Found>) {
    class Found(val id: Long, val titles: List<String>)

    suspend fun idFor(series: String): Long? {
        val query = BRACKETS.replace(series, " ").trim().ifEmpty { series }
        val want = SyncProtocol.normaliseTitle(query).ifEmpty { return null }
        val ids = search(query).filter { f -> f.titles.any { exact(it) == want } }.map { it.id }.distinct()
        return ids.singleOrNull()
    }

    private fun exact(title: String) = NOT_WORD.replace(Normalizer.normalize(title, Normalizer.Form.NFKC).lowercase(), "")

    private companion object {
        val BRACKETS = Regex("""[(\[【「『（][^)\]】」』）]*[)\]】」』）]""")
        val NOT_WORD = Regex("""[^\p{L}\p{N}]""")
    }
}
