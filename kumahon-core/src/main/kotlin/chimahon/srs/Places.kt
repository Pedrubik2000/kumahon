package chimahon.srs

import kumahub.srs.SyncProtocol
import org.json.JSONObject

/** Reading places sent to the hub (sync plan step 3): rows in, `{itemKey: place}` out. Pure: the Android side only gathers the rows. */
object Places {
    /** One manga's history row: the chapter ("volume") read, its page and when (ms or epoch seconds; [SyncProtocol.toMs] decides). */
    data class ReadRow(val title: String, val anilistId: Long?, val volume: Double, val page: Int, val at: Long)

    /** One book's bookmark: [pos] = Bookmark.characterCount (absolute explored characters), [len] = BookInfo.characterCount. */
    data class BookRow(val title: String, val pos: Long, val len: Long?, val at: Long)

    /** Per item the latest read (newest `at`; same `at`: the higher volume). Rows with no item key or never read are skipped. */
    fun read(rows: List<ReadRow>): Map<String, JSONObject> =
        rows.filter { it.at > 0 && it.volume >= 0 } // Mihon stores -1 for a chapter without a number (a special): no place
            .mapNotNull { r -> SyncProtocol.itemKey(r.anilistId, r.title)?.let { it to r } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, rs) ->
                val r = rs.maxWith(compareBy<ReadRow>({ SyncProtocol.toMs(it.at) }, { it.volume }))
                SyncProtocol.readPlace(r.volume, r.page, null, r.at) // ponytail: page count isn't stored in the DB, `pages` stays unset
            }

    /** Per title the newest bookmark; books never opened (no stamp) or at position 0 are skipped. */
    fun books(rows: List<BookRow>): Map<String, JSONObject> =
        rows.filter { it.at > 0 && it.pos > 0 }
            .mapNotNull { r -> SyncProtocol.itemKey(null, r.title)?.let { it to r } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, rs) ->
                val r = rs.maxBy { SyncProtocol.toMs(it.at) }
                SyncProtocol.bookPlace(r.pos, r.len?.takeIf { it > 0 }, r.at)
            }

    fun resume(places: List<JSONObject?>, vol: Double, pages: Int?): Int? {
        val p = places.filterNotNull()
            .filter { it.optDouble("vol", -1.0).toFloat() == vol.toFloat() }
            .maxByOrNull { SyncProtocol.toMs(it.optLong("at")) } ?: return null
        val page = p.optInt("page", -1)
        return page.takeIf { it >= 0 && (pages == null || (it < pages && p.optInt("pages", pages) == pages)) }
    }

    fun fromHub(hub: JSONObject?, vol: Double, pages: Int?, localAt: Long, now: Long = System.currentTimeMillis()): Int? =
        hub?.takeIf { SyncProtocol.toMs(it.optLong("at")).let { at -> at > SyncProtocol.toMs(localAt) && at <= now } }?.let { resume(listOf(it), vol, pages) }
}
