package eu.kanade.tachiyomi.data.coverage

import chimahon.anilist.AniListLibraryEntry
import android.app.Application
import chimahon.nearby.NearbyOrder
import eu.kanade.tachiyomi.data.anilist.AniListLibrary
import chimahon.anilist.VolumeCountsLogic
import eu.kanade.tachiyomi.data.anilist.VolumeCounts
import eu.kanade.tachiyomi.data.download.FileSize
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.online.all.PostFile
import eu.kanade.tachiyomi.source.online.all.RealDebridSource
import eu.kanade.tachiyomi.source.online.all.VolumeLabels
import eu.kanade.tachiyomi.source.online.all.WpRawParser
import eu.kanade.tachiyomi.ui.browse.source.MangaImportUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.injectLazy
import java.io.File

/**
 * Per AniList title: which volumes each Real-Debrid source has. Searches each source with the native title (romaji
 * when native finds nothing) through its normal search, keeps only posts whose title is the entry's, reads their
 * chapters (= volumes). Cached per (media id, source) in `filesDir/coverage/<media id>.json` for 24 h.
 */
class SourceCoverage(private val app: Application) {

    private val sourceManager: SourceManager by injectLazy()
    private val prefs: DownloadPreferences by injectLazy()
    private val volumeCounts: VolumeCounts by injectLazy()
    private val fileLock = Mutex()

    /** Installed Real-Debrid sources in the preferred order (pref ids first, then the built-in order); on ones only. */
    fun sources(includeOff: Boolean = false): List<HttpSource> {
        val order = prefs.realDebridSourceOrder().get()
        val off = prefs.realDebridSourcesOff().get().toSet()
        return sourceManager.getOnlineSources()
            .filter { it is RealDebridSource && (includeOff || it.id !in off) }
            .sortedBy { s ->
                order.indexOf(s.id).takeIf { it >= 0 }
                    ?: (order.size + DEFAULT_ORDER.indexOf(s.name).let { if (it < 0) DEFAULT_ORDER.size else it })
            }
    }

    class SourceRef(val id: Long, val name: String)

    fun ordered(includeOff: Boolean = false): List<SourceRef> {
        val found = sources(includeOff)
        val names = found.associate { it.id to it.name }
        val ids = NearbyOrder.merge(prefs.realDebridSourceOrder().get(), found.map { it.id })
            .filter { includeOff || it != NearbyOrder.NEARBY || it !in prefs.realDebridSourcesOff().get() }
        return ids.map { SourceRef(it, names[it] ?: NearbyOrder.NAME) }
    }

    /** Every enabled source's coverage, emitted as each answers (cache first unless [force]). */
    fun forTitle(entry: AniListLibraryEntry, force: Boolean = false): Flow<Coverage> = channelFlow {
        val cached = if (force) emptyMap() else read(entry.mediaId)
        val now = System.currentTimeMillis()
        val gate = Semaphore(PARALLEL)
        sources().forEach { source ->
            launch {
                // a cache from before Coverage.files is read again once
                val hit = cached[source.id]
                    ?.takeIf { now - it.fetchedAt < TTL && !(it.volumes.isNotEmpty() && it.files.isEmpty()) }
                val c = hit ?: gate.withPermit { fetch(entry, source) }.also { save(entry.mediaId, it) }
                maxVolume(c)?.let { volumeCounts.put(entry.mediaId, it, VolumeCountsLogic.SOURCE_COVERAGE) }
                send(c)
            }
        }
    }.flowOn(Dispatchers.IO)

    suspend fun fetch(entry: AniListLibraryEntry, source: HttpSource): Coverage {
        val base = Coverage(source.id, source.name, Coverage.State.NOT_FOUND, fetchedAt = System.currentTimeMillis())
        return try {
            val posts = listOfNotNull(entry.native, entry.romaji).distinct().firstNotNullOfOrNull { query ->
                source.getSearchManga(1, query, source.getFilterList()).mangas
                    .filter { CoverageMatch.matches(entry.titles, it.title) }
                    .ifEmpty { null }
            } ?: return base
            val used = posts.take(MAX_POSTS)
            val perPost = used.map { post ->
                (source as? RealDebridSource)?.files(post)
                    ?: source.getMangaUpdate(post, emptyList(), fetchDetails = false, fetchChapters = true).chapters
                        .map { PostFile(it.name, listOf(it.url)) }
            }
            CoverageMatch.assemble(base, entry.titles, posts.first().title, source.getMangaUrl(posts.first()), perPost, corrections()) { i, f ->
                logcat(LogPriority.INFO) { "Coverage: ${source.name} ${used[i].title}: dropped stray file ${f.label}" }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Coverage: ${source.name} for ${entry.mediaId}" }
            val message = e.message ?: e.javaClass.simpleName
            base.copy(state = if (isBotGate(e)) Coverage.State.NEEDS_VISIT else Coverage.State.ERROR, message = message)
        }
    }

    private fun file(mediaId: Long) = File(app.filesDir, "coverage/$mediaId.json")

    // chimahon --> what a link really held, learnt by RealDebridImportJob
    /** Link -> the volumes it really held; not a "<media id>.json" (cachedMaxVolumes skips it). */
    private val correctionsFile get() = File(app.filesDir, "coverage/corrections.json")

    private fun corrections(): Map<String, Set<Int>> =
        runCatching { json.decodeFromString<Map<String, Set<Int>>>(correctionsFile.readText()) }.getOrDefault(emptyMap())

    /**
     * [link] of [sourceId] held only [held] of what the coverage of [mediaId] maps to it: the other volumes stop
     * pointing at it, in the cache now and in every coverage fetched later (kept in `coverage/corrections.json`).
     */
    suspend fun recordHeld(mediaId: Long, sourceId: Long, link: String, held: Set<Int>) {
        fileLock.withLock {
            runCatching {
                correctionsFile.parentFile?.mkdirs()
                writeAtomically(correctionsFile, json.encodeToString(corrections() + (link to held)))
                val cached = read(mediaId)
                val c = cached[sourceId] ?: return@runCatching
                val fixed = c.copy(
                    volumes = CoverageMatch.corrected(c.volumes, mapOf(link to held)),
                    files = CoverageMatch.correctedFiles(c.files, mapOf(link to held)),
                )
                writeAtomically(file(mediaId), json.encodeToString((cached + (sourceId to fixed)).values.toList()))
            }.onFailure { logcat(LogPriority.WARN, it) { "Coverage correction write failed" } }
        }
    }

    private fun writeAtomically(file: File, text: String) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(text)
        check(tmp.renameTo(file)) { "Can't write ${file.name}" }
    }
    // chimahon <--

    suspend fun clearCache() = fileLock.withLock {
        File(app.filesDir, "coverage").listFiles { f -> f.name.endsWith(".json") && f.name.removeSuffix(".json").toLongOrNull() != null }
            .orEmpty().forEach { it.delete() }
    }

    /** Media id → highest volume any cached FOUND coverage has (any age), for seeding [VolumeCounts]. */
    fun cachedMaxVolumes(): Map<Long, Int> =
        File(app.filesDir, "coverage").listFiles { f -> f.name.endsWith(".json") }.orEmpty()
            .mapNotNull { f ->
                val id = f.name.removeSuffix(".json").toLongOrNull() ?: return@mapNotNull null
                read(id).values.mapNotNull { maxVolume(it) }.maxOrNull()?.let { id to it }
            }
            .toMap()

    /**
     * Media id → highest volume the FRESH cached FOUND coverage of an enabled source has (younger than [WAITING_MAX_AGE], from [sources]);
     * older or only-disabled = not listed = unknown. For Home's "waiting for a source". Reads files: off the main thread.
     */
    fun freshMaxVolumes(): Map<Long, Int> {
        val on = sources().map { it.id }.toSet()
        val now = System.currentTimeMillis()
        return File(app.filesDir, "coverage").listFiles { f -> f.name.endsWith(".json") }.orEmpty()
            .mapNotNull { f ->
                val id = f.name.removeSuffix(".json").toLongOrNull() ?: return@mapNotNull null
                read(id).values.filter { it.sourceId in on && now - it.fetchedAt < WAITING_MAX_AGE }.mapNotNull { maxVolume(it) }.maxOrNull()?.let { id to it }
            }
            .toMap()
    }

    private fun read(mediaId: Long): Map<Long, Coverage> =
        runCatching { json.decodeFromString<List<Coverage>>(file(mediaId).readText()) }.getOrDefault(emptyList())
            .associateBy { it.sourceId }

    /** Found / not found are kept; a bot gate or an error is asked again next time. */
    private suspend fun save(mediaId: Long, coverage: Coverage) {
        if (coverage.state == Coverage.State.ERROR || coverage.state == Coverage.State.NEEDS_VISIT) return
        fileLock.withLock {
            runCatching {
                val all = read(mediaId) + (coverage.sourceId to coverage)
                val file = file(mediaId)
                file.parentFile?.mkdirs()
                val tmp = File(file.path + ".tmp")
                tmp.writeText(json.encodeToString(all.values.toList()))
                check(tmp.renameTo(file)) { "Can't write ${file.name}" }
            }.onFailure { logcat(LogPriority.WARN, it) { "Coverage cache write failed" } }
        }
    }

    companion object {
        private const val PARALLEL = 3
        private const val MAX_POSTS = 5
        private const val TTL = 24 * 60 * 60 * 1000L
        private const val WAITING_MAX_AGE = 7 * 24 * 60 * 60 * 1000L
        private val json = Json { ignoreUnknownKeys = true }

        private fun maxVolume(c: Coverage): Int? =
            c.volumes.keys.maxOrNull()?.takeIf { c.state == Coverage.State.FOUND && it > 0 }

        /** Built-in order (Source.name) when the preference has no say. */
        val DEFAULT_ORDER = listOf("X3DL", "Excnn", "Rawxt", "Manga Zone", "Nyaa (raw manga)", "BsZip", "A-Z Manga")

        /**
         * A Cloudflare / bot gate the app's own WebView step didn't pass: 403/503, or the interceptor's bypass failure.
         * Never worked around: the user opens the source once in the WebView.
         */
        fun isBotGate(e: Throwable): Boolean = generateSequence(e) { it.cause }.any {
            (it is HttpException && (it.code == 403 || it.code == 503)) ||
                it.javaClass.simpleName == "CloudflareBypassException"
        }
    }
}
