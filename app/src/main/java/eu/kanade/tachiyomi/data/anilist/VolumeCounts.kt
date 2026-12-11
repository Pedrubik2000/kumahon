package eu.kanade.tachiyomi.data.anilist

import android.app.Application
import chimahon.anilist.VolumeCountsLogic
import eu.kanade.tachiyomi.data.coverage.SourceCoverage
import eu.kanade.tachiyomi.data.mangadex.VolumeCovers
import eu.kanade.tachiyomi.data.mangaupdates.MangaUpdates
import eu.kanade.tachiyomi.util.system.connectivityManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.injectLazy
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Volumes out so far of titles AniList gives no count for (RELEASING ones): learned from source coverage (the title
 * page) and, in the background, from MangaUpdates' stated count, else MangaDex's covers by volume. One small JSON
 * file, `anilist/volume_counts.json`.
 */
class VolumeCounts(private val app: Application) {

    private val volumeCovers: VolumeCovers by injectLazy()
    private val mangaUpdates = MangaUpdates()
    private val coverage: SourceCoverage by injectLazy()

    private val file get() = File(app.filesDir, "anilist/volume_counts.json")
    private val lock = Mutex()

    // ponytail: first use reads the file on the caller's thread (a few KB); GlassTitlesModel reads it on IO
    private val known by lazy {
        MutableStateFlow(runCatching { json.decodeFromString<Map<Long, VolumeCountsLogic.Known>>(file.readText()) }.getOrDefault(emptyMap()))
    }
    private val _counts by lazy { MutableStateFlow(VolumeCountsLogic.countsOf(known.value)) }

    /** Media id → volumes out so far. */
    val counts: StateFlow<Map<Long, Int>> get() = _counts.asStateFlow()

    fun get(mediaId: Long): Int? = counts.value[mediaId]

    /** Keeps the highest count seen; [count] null or 0 = asked, nothing found. */
    suspend fun put(mediaId: Long, count: Int?, source: String) {
        putAll(mapOf(mediaId to count), source)
    }

    private suspend fun putAll(found: Map<Long, Int?>, source: String) {
        val now = System.currentTimeMillis()
        edit { old -> old + found.map { (id, c) -> id to VolumeCountsLogic.merge(old[id], c, source, now) } }
    }

    private suspend fun edit(change: (Map<Long, VolumeCountsLogic.Known>) -> Map<Long, VolumeCountsLogic.Known>): Unit = withIOContext {
        lock.withLock {
            val old = known.value
            val new = change(old)
            if (new == old) return@withLock
            known.value = new
            _counts.value = VolumeCountsLogic.countsOf(new)
            runCatching {
                file.parentFile?.mkdirs()
                val tmp = File(file.path + ".tmp")
                tmp.writeText(json.encodeToString(new))
                check(tmp.renameTo(file)) { "Can't write ${file.name}" }
            }.onFailure { logcat(LogPriority.WARN, it) { "Volume counts write failed" } }
        }
    }

    private val running = AtomicBoolean(false)

    @Volatile
    private var done = false

    /**
     * Once per app run: seeds from the coverage cache, then for each of [entries] (in that order) that needs it asks
     * MangaUpdates ([askMangaUpdates]) and, when that gave no number, MangaDex ([shouldAsk]); one title at a time with
     * [PAUSE] between. Any failure (429, 5xx, a challenge page, a redirect, offline) stops the run; the next app start
     * tries again. A cancelled run (the shell closed) starts over next time.
     */
    suspend fun fill(entries: List<AniListLibrary.Entry>) {
        if (done || !running.compareAndSet(false, true)) return
        try {
            val seed = coverage.cachedMaxVolumes()
            putAll(seed, VolumeCountsLogic.SOURCE_COVERAGE)
            if (app.connectivityManager.isActiveNetworkMetered) {
                logcat(LogPriority.INFO) { "Volume counts: metered network, not asking MangaUpdates or MangaDex" }
                return
            }
            val now = System.currentTimeMillis()
            fun askMu(e: AniListLibrary.Entry) =
                VolumeCountsLogic.askMangaUpdates(known.value[e.mediaId], e.mediaStatus == "RELEASING", now)
            val todo = entries
                .filter { (it.volumes ?: 0) <= 0 }
                .filter { askMu(it) || VolumeCountsLogic.shouldAsk(known.value[it.mediaId], now) }
            var asked = 0
            var fromMu = 0
            var fromDex = 0
            var stop: String? = null
            for ((i, e) in todo.withIndex()) {
                if (i > 0) delay(PAUSE)
                try {
                    if (askMu(e)) {
                        val r = mangaUpdates.volumes(e)
                        if (r?.volumes != null) fromMu++
                        val at = System.currentTimeMillis()
                        edit { old -> old + (e.mediaId to VolumeCountsLogic.withMangaUpdates(old[e.mediaId], r?.volumes, r?.completed == true, seed[e.mediaId], at)) }
                    }
                    // MangaUpdates gave no number (now or before) and nothing else did either
                    if (VolumeCountsLogic.shouldAsk(known.value[e.mediaId], now)) {
                        val covers = volumeCovers.get(e, rethrow = true)
                        val max = covers.keys.maxOrNull()?.toInt()?.takeIf { it > 0 }
                        if (max != null) fromDex++
                        put(e.mediaId, max, VolumeCountsLogic.SOURCE_MANGADEX)
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (x: Exception) {
                    stop = x.message ?: x.javaClass.simpleName
                    break
                }
                asked++
            }
            logcat(LogPriority.INFO) {
                "Volume counts: asked $asked of ${todo.size}, found MangaUpdates $fromMu, MangaDex $fromDex, " +
                    "coverage seed ${seed.size}" + (stop?.let { ", stopped: $it" } ?: "")
            }
            done = true
        } finally {
            running.set(false)
        }
    }

    companion object {
        const val PAUSE = 1_500L
        private val json = Json { ignoreUnknownKeys = true }
    }
}
