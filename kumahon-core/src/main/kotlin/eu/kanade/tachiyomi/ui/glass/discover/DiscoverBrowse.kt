package eu.kanade.tachiyomi.ui.glass.discover

import chimahon.anilist.AniListLibraryEntry
import chimahon.anilist.AniListLibraryTag
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

typealias Length = chimahon.anilist.Length

enum class MyList { HIDE, ONLY_PLANNING }

data class BrowseFilters(
    val search: String = "",
    val genres: Set<String> = emptySet(),
    val status: String? = null,
    val length: Length? = null,
    val myList: MyList? = null,
    val tagsIn: Set<String> = emptySet(),
    val tagsOut: Set<String> = emptySet(),
) {
    val isEmpty: Boolean get() = this == BrowseFilters()

    fun cycleTag(tag: String): BrowseFilters = when (tag) {
        in tagsIn -> copy(tagsIn = tagsIn - tag, tagsOut = tagsOut + tag)
        in tagsOut -> copy(tagsOut = tagsOut - tag)
        else -> copy(tagsIn = tagsIn + tag)
    }

    fun variables(page: Int, adultAllowed: Boolean): JsonObject = buildJsonObject {
        put("page", page)
        putJsonArray("sort") {
            if (search.isNotBlank()) add("SEARCH_MATCH")
            add("POPULARITY_DESC")
        }
        if (search.isNotBlank()) put("search", search.trim())
        if (genres.isNotEmpty()) putJsonArray("genres") { genres.forEach { add(it) } }
        if (tagsIn.isNotEmpty()) putJsonArray("tagIn") { tagsIn.forEach { add(it) } }
        if (tagsOut.isNotEmpty()) putJsonArray("tagNotIn") { tagsOut.forEach { add(it) } }
        status?.let { put("status", it) }
        length?.gt?.let { put("volGt", it) }
        length?.lt?.let { put("volLt", it) }
        if (!adultAllowed) put("isAdult", false)
        when (myList) {
            MyList.HIDE -> put("onList", false)
            MyList.ONLY_PLANNING -> put("onList", true)
            null -> Unit
        }
    }

    companion object {
        val GENRES = listOf(
            "Action", "Adventure", "Comedy", "Drama", "Ecchi", "Fantasy", "Horror", "Mahou Shoujo", "Mecha", "Music",
            "Mystery", "Psychological", "Romance", "Sci-Fi", "Slice of Life", "Sports", "Supernatural", "Thriller",
        )
    }
}

data class BrowseState(
    val filters: BrowseFilters,
    val entries: List<AniListLibraryEntry> = emptyList(),

    val page: Int = 0,
    val hasNext: Boolean = true,
    val loading: Boolean = false,
)

data class Recs(val by: Map<Long, String> = emptyMap(), val extra: List<AniListLibraryEntry> = emptyList())

class BrowsePage(val entries: List<AniListLibraryEntry>, val hasNext: Boolean, val adultAllowed: Boolean?)

class RecPair(val from: Long, val rating: Int, val entry: AniListLibraryEntry, val country: String?, val adult: Boolean?)

object PlanningRule {
    fun mayWrite(currentStatus: String?): Boolean = currentStatus.isNullOrEmpty()
}

class SyncLru<K, V>(private val max: Int) {
    private val map = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>) = size > max
    }

    fun get(key: K): V? = synchronized(map) { map[key] }

    fun put(key: K, value: V) { synchronized(map) { map[key] = value } }

    fun clear() { synchronized(map) { map.clear() } }

    val size: Int get() = synchronized(map) { map.size }
}

class MangaDetails(val entry: AniListLibraryEntry, val description: String?)

object DiscoverParse {
    fun parseListStatus(body: String): String? =
        json.decodeFromString<DResponse>(body).data.media?.mediaListEntry?.status

    fun parseDetails(body: String): MangaDetails? =
        json.decodeFromString<DResponse>(body).data.media?.let { MangaDetails(it.toEntry(), plain(it.description)) }

    fun plain(html: String?): String? = html?.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        ?.replace(Regex("<[^>]+>"), "")?.replace("&amp;", "&")?.replace("&quot;", "\"")?.replace("&#039;", "'")?.trim()?.ifEmpty { null }

    private val json = Json { ignoreUnknownKeys = true }

    fun parseBrowse(body: String): BrowsePage {
        val d = json.decodeFromString<DResponse>(body).data
        return BrowsePage(
            entries = d.page?.media.orEmpty().map { it.toEntry() },
            hasNext = d.page?.pageInfo?.hasNextPage == true,
            adultAllowed = d.viewer?.options?.displayAdultContent,
        )
    }

    fun parseRecs(body: String): Pair<List<RecPair>, Boolean?> {
        val d = json.decodeFromString<DResponse>(body).data
        val pairs = d.page?.media.orEmpty().flatMap { m ->
            m.recommendations?.nodes.orEmpty().mapNotNull { n ->
                n.mediaRecommendation?.let { RecPair(m.id, n.rating ?: 0, it.toEntry(), it.countryOfOrigin, it.isAdult) }
            }
        }
        return pairs to d.viewer?.options?.displayAdultContent
    }
}

private fun DMedia.toEntry() = AniListLibraryEntry(
    mediaId = id,
    status = mediaListEntry?.status ?: "",
    native = title?.native,
    romaji = title?.romaji,
    english = title?.english,
    cover = coverImage?.large,
    coverLarge = coverImage?.extraLarge,
    banner = bannerImage,
    volumes = volumes,
    chapters = chapters,
    mediaStatus = status,
    format = format,
    genres = genres.orEmpty(),
    tags = tags.orEmpty().map {
        AniListLibraryTag(it.name, it.rank ?: 0, it.isMediaSpoiler == true || it.isGeneralSpoiler == true)
    },
    averageScore = averageScore,
    popularity = popularity,
    year = startDate?.year,
)

@Serializable
private class DResponse(val data: DData)

@Serializable
private class DData(
    @SerialName("Page") val page: DPage? = null,
    @SerialName("Viewer") val viewer: DViewer? = null,
    @SerialName("Media") val media: DMedia? = null,
)

@Serializable
private class DPage(val pageInfo: DPageInfo? = null, val media: List<DMedia> = emptyList())

@Serializable
private class DPageInfo(val hasNextPage: Boolean = false)

@Serializable
private class DViewer(val options: DOptions? = null)

@Serializable
private class DOptions(val displayAdultContent: Boolean? = null)

@Serializable
private class DMedia(
    val id: Long = 0,
    val title: DTitle? = null,
    val coverImage: DCover? = null,
    val bannerImage: String? = null,
    val volumes: Int? = null,
    val chapters: Int? = null,
    val status: String? = null,
    val format: String? = null,
    val genres: List<String>? = null,
    val tags: List<DTag>? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: DDate? = null,
    val isAdult: Boolean? = null,
    val description: String? = null,
    val countryOfOrigin: String? = null,
    val mediaListEntry: DListEntry? = null,
    val recommendations: DRecs? = null,
)

@Serializable
private class DTitle(val native: String? = null, val romaji: String? = null, val english: String? = null)

@Serializable
private class DCover(val large: String? = null, val extraLarge: String? = null)

@Serializable
private class DTag(
    val name: String,
    val rank: Int? = null,
    val isMediaSpoiler: Boolean? = null,
    val isGeneralSpoiler: Boolean? = null,
)

@Serializable
private class DDate(val year: Int? = null)

@Serializable
private class DListEntry(val status: String? = null)

@Serializable
private class DRecs(val nodes: List<DRec> = emptyList())

@Serializable
private class DRec(val rating: Int? = null, val mediaRecommendation: DMedia? = null)
