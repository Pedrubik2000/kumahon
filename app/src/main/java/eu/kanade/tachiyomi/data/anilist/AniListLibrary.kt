package eu.kanade.tachiyomi.data.anilist

import chimahon.anilist.AniListClient
import android.app.Application
import chimahon.anilist.AniListLibraryEntry
import eu.kanade.domain.track.model.toDomainTrack
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.ui.browse.source.MangaImportUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.source.local.LocalSource
import uy.kohesive.injekt.injectLazy
import java.io.File

/**
 * Pedro's AniList manga list (one `MediaListCollection` request), kept as one JSON file in filesDir and in memory.
 * A title on the tablet is bound to its AniList entry by a normal AniList track row ([link]).
 */
class AniListLibrary(private val app: Application) {

    @Serializable
    private data class Saved(val refreshedAt: Long = 0, val entries: List<AniListLibraryEntry> = emptyList())

    private val trackerManager: TrackerManager by injectLazy()
    private val getFavorites: GetFavorites by injectLazy()
    private val getTracks: GetTracks by injectLazy()
    private val insertTrack: InsertTrack by injectLazy()

    private val file get() = File(app.filesDir, "anilist/list.json")

    // ponytail: first use reads the file on the caller's thread (~300 KB); move to a load() at app start if it shows
    private val saved by lazy {
        runCatching { json.decodeFromString<Saved>(file.readText()) }.getOrDefault(Saved())
    }
    private val _entries by lazy { MutableStateFlow(saved.entries.filterNot { it.format == NOVEL }) } // lists saved before
    private val _refreshedAt by lazy { MutableStateFlow(saved.refreshedAt) }
    private val _error = MutableStateFlow<String?>(null)

    val entries: StateFlow<List<AniListLibraryEntry>> get() = _entries.asStateFlow()

    /** Epoch millis of the last successful refresh, 0 = never. */
    val refreshedAt: StateFlow<Long> get() = _refreshedAt.asStateFlow()

    /** Message of the last failed refresh, null after a good one. The old list stays. */
    val error: StateFlow<String?> = _error.asStateFlow()

    /** The list entry, else a title not on the list that Discover opened ([remember]). */
    fun get(mediaId: Long): AniListLibraryEntry? = _entries.value.firstOrNull { it.mediaId == mediaId } ?: visited[mediaId]

    // ponytail: memory only, lost on restart; a title page that needs more fetches the media itself
    private val visited = java.util.concurrent.ConcurrentHashMap<Long, AniListLibraryEntry>()

    /** Discover: keeps a title that is not on the list (status "") so a title screen can load it by media id. */
    fun remember(entry: AniListLibraryEntry) {
        visited[entry.mediaId] = entry
    }

    /** Fetch → save → emit. On failure the cached list stays and [error] says why. */
    suspend fun refresh(): Result<Unit> = withIOContext {
        runCatching {
            val anilist = trackerManager.aniList
            check(anilist.isLoggedIn) { "Not logged in to AniList" }
            val list = AniListLibraryEntry.parseList(anilist.core.getMangaListCollection(anilist.getUsername().toInt()))
            val now = System.currentTimeMillis()
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(json.encodeToString(Saved(now, list)))
            check(tmp.renameTo(file)) { "Can't write ${file.name}" }
            _entries.value = list
            _refreshedAt.value = now
            _error.value = null
            eu.kanade.tachiyomi.data.pace.Pace.flushAll()
        }.onFailure {
            logcat(LogPriority.WARN, it) { "AniList list refresh failed" }
            _error.value = it.message ?: it.javaClass.simpleName
        }
    }

    /** Puts one entry (an edit just made on AniList) into the cache and its file; a new media id is added. */
    suspend fun replace(entry: AniListLibraryEntry) = withIOContext {
        val list = _entries.value.filterNot { it.mediaId == entry.mediaId } + entry
        _entries.value = list
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(json.encodeToString(Saved(_refreshedAt.value, list)))
            check(tmp.renameTo(file)) { "Can't write ${file.name}" }
        }.onFailure { logcat(LogPriority.WARN, it) { "AniList cache write failed" } }
    }

    /**
     * Binds a local manga to an AniList media: a normal AniList track row, made through the tracker's bind, so the
     * title is also on Pedro's AniList list (added as Plan to read when it wasn't). Nothing when logged out or when the
     * manga already has an AniList track. lastChapterRead = AniList's volume count (local chapters are volumes).
     * True when a track row was written.
     */
    suspend fun link(mangaId: Long, mediaId: Long, title: String, chapters: Long): Boolean = withIOContext {
        val anilist = trackerManager.aniList
        if (!anilist.isLoggedIn) return@withIOContext false
        if (getTracks.await(mangaId).any { it.trackerId == anilist.id }) return@withIOContext false
        val track = Track.create(anilist.id).apply {
            manga_id = mangaId
            remote_id = mediaId
            this.title = title
            total_chapters = chapters
            tracking_url = AniListClient.mangaUrl(mediaId)
        }
        anilist.bind(track, hasReadChapters = false) // local manga: bind sets lastChapterRead = live progressVolumes
        insertTrack.await(track.toDomainTrack(idRequired = false)!!)
        true
    }

    data class LinkProposal(val mangaId: Long, val mangaTitle: String, val entry: AniListLibraryEntry)

    /** [matches] to confirm; [unmatched] = titles of local series with no AniList track and no title match. */
    data class LinkProposals(val matches: List<LinkProposal>, val unmatched: List<String>)

    suspend fun mediaId(mangaId: Long): Long? = withIOContext {
        getTracks.await(mangaId).firstOrNull { it.trackerId == trackerManager.aniList.id }?.remoteId
    }

    suspend fun nativeTitle(mangaId: Long): String? = mediaId(mangaId)?.let { get(it) }?.native?.takeIf { it.isNotBlank() }

    suspend fun setChapter(mediaId: Long, chapter: Int): Boolean = try {
        trackerManager.aniList.core.saveProgress(mediaId, chapter)
        get(mediaId)?.let { replace(it.copy(progress = chapter)) }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logcat(LogPriority.WARN, e) { "AniList chapter write failed" }
        false
    }

    suspend fun liveProgress(mediaId: Long): Int? = try {
        trackerManager.aniList.core.progressOf(mediaId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** For every favourite local series without an AniList track: the cached entry whose title matches. */
    suspend fun proposeLinks(): LinkProposals = withIOContext {
        val anilistId = trackerManager.aniList.id
        val local = getFavorites.await().filter { it.source == LocalSource.ID }
        val tracks = getTracks.await(local.map { it.id })
        val todo = local.filter { m -> tracks[m.id].orEmpty().none { it.trackerId == anilistId } }
        val list = _entries.value
        val matched = todo.map { m -> m to match(listOf(m.title, m.url), list) }
        LinkProposals(
            matches = matched.mapNotNull { (m, e) -> e?.let { LinkProposal(m.id, m.title, it) } },
            unmatched = matched.filter { it.second == null }.map { it.first.title },
        )
    }

    /** Applies confirmed (mangaId, mediaId) pairs; returns how many got a track row. */
    suspend fun applyLinks(pairs: List<Pair<Long, Long>>): Int = pairs.count { (mangaId, mediaId) ->
        val entry = get(mediaId) ?: return@count false
        runCatching {
            link(mangaId, mediaId, entry.romaji ?: entry.titles.first(), (entry.chapters ?: 0).toLong())
        }.onFailure { logcat(LogPriority.WARN, it) { "AniList link failed: $mangaId -> $mediaId" } }.getOrDefault(false)
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** AniList keeps light novels in the manga list; the manga screens leave them out everywhere. */
        const val NOVEL = AniListLibraryEntry.NOVEL

        /**
         * The entry one of [names] (a local series' title, its folder name) belongs to: same [MangaImportUtil.seriesKey]
         * as the entry's native, romaji or english title. The names are also tried without volume marks.
         */
        fun match(names: List<String>, entries: List<AniListLibraryEntry>): AniListLibraryEntry? {
            val keys = names.flatMap { listOf(it, MangaImportUtil.seriesTitle(it)) }
                .map { MangaImportUtil.seriesKey(it) }
                .filter { it.isNotEmpty() }
                .toSet()
            return entries.firstOrNull { e -> e.titles.any { MangaImportUtil.seriesKey(it) in keys } }
        }

        /**
         * The entry a series folder belongs to. [id] (its ComicInfo `<Web>`, [aniListId]) decides alone: that entry,
         * or none when the title is not on the list. Else the entry whose native title is the folder's [native]
         * (ComicInfo summary, [summaryTitles]), else [match] on [names] (folder name, `<Series>`, english) + native.
         */
        fun matchFolder(id: Long?, native: String?, names: List<String>, entries: List<AniListLibraryEntry>): AniListLibraryEntry? {
            if (id != null) return entries.firstOrNull { it.mediaId == id }
            val key = native?.let { MangaImportUtil.seriesKey(it) }.orEmpty()
            if (key.isNotEmpty()) {
                entries.firstOrNull { e -> e.native?.let { MangaImportUtil.seriesKey(it) } == key }?.let { return it }
            }
            return match(names + listOfNotNull(native), entries)
        }

        private val aniListUrl = Regex("""anilist\.co/manga/(\d+)""")

        /** The media id in a ComicInfo `<Web>` ("https://anilist.co/manga/114960"), else null. */
        fun aniListId(web: String?): Long? =
            web?.let { aniListUrl.find(it) }?.groupValues?.get(1)?.toLongOrNull()

        /**
         * native and english title of a ComicInfo `<Summary>` written by the import job: "native\n\nenglish\n\n...".
         * Line 3 is the description when AniList has no english title: it then just matches nothing.
         */
        fun summaryTitles(summary: String?): Pair<String?, String?> {
            val lines = summary?.lines().orEmpty().map { it.trim() }
            return lines.getOrNull(0)?.ifBlank { null } to lines.getOrNull(2)?.ifBlank { null }
        }

        /**
         * [xml] (a ComicInfo.xml) with `<Web>[url]</Web>` put before its end tag, the rest unchanged (a re-encode
         * would drop elements the ComicInfo class doesn't know); null when it has a Web element or no end tag.
         */
        fun withWeb(xml: String, url: String): String? {
            if ("<Web>" in xml) return null
            val end = xml.lastIndexOf("</ComicInfo>").takeIf { it >= 0 } ?: return null
            return xml.substring(0, end) + "  <Web>$url</Web>\n" + xml.substring(end)
        }
    }
}
