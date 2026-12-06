package eu.kanade.tachiyomi.data.download

import eu.kanade.tachiyomi.source.model.SManga
import org.json.JSONArray
import org.json.JSONObject

internal data class AniListEntry(
    val id: Long,
    val romaji: String?,
    val native: String?,
    val english: String?,
    val chapters: Long,
    val description: String?,
    val status: String?,
    val genres: List<String>,
    val story: String?,
    val art: String?,
    val cover: String?,
) {
    val names get() = listOfNotNull(native, romaji, english)

    fun toManga(): SManga = SManga.create().also { m ->
        m.title = romaji.orEmpty()
        m.author = story
        m.artist = art
        m.description = listOfNotNull(native, english, description).joinToString("\n\n")
        m.genre = genres.joinToString()
        m.status = when (status) {
            "RELEASING" -> SManga.ONGOING
            "FINISHED" -> SManga.COMPLETED
            "CANCELLED" -> SManga.CANCELLED
            "HIATUS" -> SManga.ON_HIATUS
            else -> SManga.UNKNOWN
        }
    }

    companion object {
        const val FIELDS = "id chapters title { romaji native english } description(asHtml: false) status genres " +
            "staff(perPage: 6) { edges { role node { name { full } } } } coverImage { extraLarge }"

        fun parse(media: JSONObject): AniListEntry {
            val title = media.optJSONObject("title") ?: JSONObject()
            val staff = media.optJSONObject("staff")?.optJSONArray("edges")?.objects().orEmpty()
            fun people(role: String) = staff.filter { it.optString("role").contains(role, ignoreCase = true) }
                .mapNotNull { it.optJSONObject("node")?.optJSONObject("name")?.str("full") }
                .joinToString().ifBlank { null }
            return AniListEntry(
                id = media.optLong("id"),
                romaji = title.str("romaji"),
                native = title.str("native"),
                english = title.str("english"),
                chapters = media.optLong("chapters"),
                description = media.str("description")?.replace(Regex("<[^>]+>"), "")?.trim(),
                status = media.str("status"),
                genres = media.optJSONArray("genres")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty(),
                story = people("Story"),
                art = people("Art"),
                cover = media.optJSONObject("coverImage")?.str("extraLarge"),
            )
        }

        private fun JSONArray.objects() = List(length()) { getJSONObject(it) }

        private fun JSONObject.str(key: String) = if (isNull(key)) null else optString(key).ifBlank { null }
    }
}
