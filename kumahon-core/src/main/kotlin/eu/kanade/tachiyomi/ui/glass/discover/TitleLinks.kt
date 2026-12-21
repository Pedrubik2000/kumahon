package eu.kanade.tachiyomi.ui.glass.discover

import chimahon.anilist.AniListLibraryEntry
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class LinkKind { MANGA, NOVEL, ANIME }

data class LinkedTitle(val entry: AniListLibraryEntry, val kind: LinkKind, val label: String)

data class StaffPerson(val id: Long, val name: String, val roles: List<String>, val image: String?)

data class TitleLinks(
    val relations: List<LinkedTitle> = emptyList(),
    val staff: List<StaffPerson> = emptyList(),
    val moreStaff: Boolean = false,
    val staffPage: Int = 0,
    val adultAllowed: Boolean = false,
) {
    val isEmpty: Boolean get() = relations.isEmpty() && staff.isEmpty()
}

data class StaffWorks(
    val name: String = "",
    val image: String? = null,
    val manga: List<LinkedTitle> = emptyList(),
    val anime: List<LinkedTitle> = emptyList(),
    val nextType: String? = TitleLinksParse.MANGA,
    val nextPage: Int = 1,
)

object TitleLinksParse {
    const val MANGA = "MANGA"
    const val ANIME = "ANIME"
    const val FIRST_SHOWN = 6

    private val json = Json { ignoreUnknownKeys = true }

    private val firstRelations = listOf("SEQUEL", "PREQUEL")

    private val storyOrArt = Regex("^(original )?(story|creator|art|illustration)( ?& ?(story|art))?$")

    fun aniListUrl(kind: LinkKind, id: Long): String =
        "https://anilist.co/" + (if (kind == LinkKind.ANIME) "anime/" else "manga/") + id

    fun kumapieLink(id: Long, debug: Boolean = false): String = (if (debug) "kumapie-debug" else "kumapie") + "://anime/" + id

    fun isStoryOrArt(role: String): Boolean = storyOrArt.matches(role.substringBefore('(').trim().lowercase())

    fun page(old: TitleLinks?, body: String): TitleLinks {
        val d = json.decodeFromString<LResponse>(body).data
        val adult = d.viewer?.options?.displayAdultContent ?: old?.adultAllowed ?: false
        val media = d.media ?: return old ?: TitleLinks(adultAllowed = adult)
        val relations = old?.relations ?: media.relations?.edges.orEmpty()
            .mapNotNull { e -> e.node?.let { linked(it, e.relationType.orEmpty(), adult) } }
            .sortedBy { firstRelations.indexOf(it.label).let { i -> if (i < 0) firstRelations.size else i } }
        val staff = mergeStaff(old?.staff.orEmpty(), media.staff?.edges.orEmpty().mapNotNull { e ->
            e.node?.let { n ->
                StaffPerson(n.id, n.name?.native?.trim()?.ifEmpty { null } ?: n.name?.full?.trim().orEmpty(), listOfNotNull(e.role?.trim()?.ifEmpty { null }), portrait(n.image?.large))
            }
        })
        return TitleLinks(relations, staff, media.staff?.pageInfo?.hasNextPage == true, (old?.staffPage ?: 0) + 1, adult)
    }

    fun mergeStaff(old: List<StaffPerson>, new: List<StaffPerson>): List<StaffPerson> {
        val byId = LinkedHashMap<Long, StaffPerson>()
        (old + new).forEach { p ->
            val had = byId[p.id]
            byId[p.id] = if (had == null) p else had.copy(roles = (had.roles + p.roles).distinct())
        }
        return byId.values.sortedBy { p -> if (p.roles.any(::isStoryOrArt)) 0 else 1 }
    }

    fun works(old: StaffWorks, type: String, body: String, adultAllowed: Boolean): StaffWorks {
        val staff = json.decodeFromString<LResponse>(body).data.staff ?: return old.copy(nextType = null)
        val got = staff.staffMedia?.edges.orEmpty().mapNotNull { e -> e.node?.let { linked(it, e.staffRole.orEmpty(), adultAllowed) } }
        fun add(list: List<LinkedTitle>) = (list + got).groupBy { it.entry.mediaId }.values.map { same ->
            same.first().copy(label = same.map { it.label }.filter { it.isNotEmpty() }.distinct().joinToString(", "))
        }
        val more = staff.staffMedia?.pageInfo?.hasNextPage == true
        val next = when {
            more -> type
            type == MANGA -> ANIME
            else -> null
        }
        return old.copy(
            name = staff.name?.native?.trim()?.ifEmpty { null } ?: staff.name?.full?.trim() ?: old.name,
            image = portrait(staff.image?.large) ?: old.image,
            manga = if (type == MANGA) add(old.manga) else old.manga,
            anime = if (type == ANIME) add(old.anime) else old.anime,
            nextType = next,
            nextPage = if (more) old.nextPage + 1 else 1,
        )
    }

    private fun portrait(url: String?): String? = url?.takeUnless { it.isBlank() || it.contains("/default.") }

    private fun linked(m: LMedia, label: String, adultAllowed: Boolean): LinkedTitle? {
        if (m.isAdult == true && !adultAllowed) return null
        val kind = when {
            m.type == ANIME && m.format != "MUSIC" -> LinkKind.ANIME
            m.type == MANGA && m.format == "NOVEL" -> LinkKind.NOVEL
            m.type == MANGA -> LinkKind.MANGA
            else -> return null
        }
        return LinkedTitle(
            AniListLibraryEntry(
                mediaId = m.id,
                status = m.mediaListEntry?.status.orEmpty(),
                native = m.title?.native,
                romaji = m.title?.romaji,
                english = m.title?.english,
                cover = m.coverImage?.large,
                coverLarge = m.coverImage?.extraLarge,
                banner = m.bannerImage,
                volumes = m.volumes,
                chapters = m.chapters,
                mediaStatus = m.status,
                format = m.format,
                genres = m.genres.orEmpty(),
                averageScore = m.averageScore,
                popularity = m.popularity,
                year = m.startDate?.year,
            ),
            kind,
            label,
        )
    }
}

@Serializable
private class LResponse(val data: LData)

@Serializable
private class LData(
    @SerialName("Media") val media: LMediaLinks? = null,
    @SerialName("Staff") val staff: LStaff? = null,
    @SerialName("Viewer") val viewer: LViewer? = null,
)

@Serializable
private class LViewer(val options: LOptions? = null)

@Serializable
private class LOptions(val displayAdultContent: Boolean? = null)

@Serializable
private class LMediaLinks(val relations: LRelations? = null, val staff: LStaffConnection? = null)

@Serializable
private class LRelations(val edges: List<LRelationEdge> = emptyList())

@Serializable
private class LRelationEdge(val relationType: String? = null, val node: LMedia? = null)

@Serializable
private class LStaffConnection(val pageInfo: LPageInfo? = null, val edges: List<LStaffEdge> = emptyList())

@Serializable
private class LStaffEdge(val role: String? = null, val node: LPerson? = null)

@Serializable
private class LPerson(val id: Long, val name: LName? = null, val image: LImage? = null)

@Serializable
private class LName(val full: String? = null, val native: String? = null)

@Serializable
private class LImage(val large: String? = null)

@Serializable
private class LPageInfo(val hasNextPage: Boolean = false)

@Serializable
private class LStaff(val name: LName? = null, val image: LImage? = null, val staffMedia: LStaffMedia? = null)

@Serializable
private class LStaffMedia(val pageInfo: LPageInfo? = null, val edges: List<LWorkEdge> = emptyList())

@Serializable
private class LWorkEdge(val staffRole: String? = null, val node: LMedia? = null)

@Serializable
private class LMedia(
    val id: Long,
    val type: String? = null,
    val format: String? = null,
    val status: String? = null,
    val title: LTitle? = null,
    val coverImage: LCover? = null,
    val bannerImage: String? = null,
    val volumes: Int? = null,
    val chapters: Int? = null,
    val genres: List<String>? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val startDate: LDate? = null,
    val isAdult: Boolean? = null,
    val mediaListEntry: LListEntry? = null,
)

@Serializable
private class LTitle(val native: String? = null, val romaji: String? = null, val english: String? = null)

@Serializable
private class LCover(val large: String? = null, val extraLarge: String? = null)

@Serializable
private class LDate(val year: Int? = null)

@Serializable
private class LListEntry(val status: String? = null)

object TitleLinksText {
    fun count(n: Int, more: Boolean): String = if (more) "$n+" else "$n"

    fun relation(type: String): String = when (type) {
        "SPIN_OFF" -> "Spin-off"
        "SIDE_STORY" -> "Side story"
        else -> type.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

    fun listStatus(status: String, anime: Boolean): String? = when (status) {
        "CURRENT" -> if (anime) "Watching" else "Reading"
        "PLANNING" -> if (anime) "Plan to watch" else "Plan to read"
        "COMPLETED" -> "Completed"
        "PAUSED" -> "Paused"
        "DROPPED" -> "Dropped"
        "REPEATING" -> if (anime) "Rewatching" else "Rereading"
        else -> null
    }

    fun seriesStatus(status: String?): String? = when (status) {
        "FINISHED" -> "Finished"
        "RELEASING" -> "Releasing"
        "NOT_YET_RELEASED" -> "Not yet released"
        "CANCELLED" -> "Cancelled"
        "HIATUS" -> "Hiatus"
        else -> null
    }

    fun kind(k: LinkKind): String = when (k) {
        LinkKind.MANGA -> "Manga"
        LinkKind.NOVEL -> "Novel"
        LinkKind.ANIME -> "Anime"
    }

    fun line(t: LinkedTitle, relation: Boolean = true): String = listOfNotNull(
        if (relation) relation(t.label) else t.label.ifEmpty { null },
        listStatus(t.entry.status, t.kind == LinkKind.ANIME) ?: seriesStatus(t.entry.mediaStatus),
    ).joinToString(" · ")
}
