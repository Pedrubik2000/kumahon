package eu.kanade.tachiyomi.data.pace

import android.app.Application
import android.content.Context
import chimahon.anilist.AniListLibraryEntry
import chimahon.anilist.Cadence
import chimahon.anilist.Magazines
import chimahon.anilist.OfficialPace
import chimahon.anilist.PaceEngine
import chimahon.anilist.PaceLogic
import chimahon.anilist.PaceRemote
import chimahon.anilist.PaceState
import chimahon.anilist.PaceStorage
import eu.kanade.tachiyomi.data.anilist.AniListLibrary
import eu.kanade.tachiyomi.data.mangadex.VolumeCovers
import eu.kanade.tachiyomi.data.mangaupdates.MangaUpdates
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import logcat.LogPriority
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.LocalDate

object Pace {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val prefs by lazy { Injekt.get<Application>().getSharedPreferences("kumahon_pace_v2", Context.MODE_PRIVATE) }

    private val lookedRun = HashSet<Long>()

    private val reads = Mutex()

    private val site by lazy {
        Injekt.get<NetworkHelper>().client.newBuilder().apply { interceptors().removeAll { it is CloudflareInterceptor } }.build()
    }

    private val library get() = Injekt.get<AniListLibrary>()

    val reading = chimahon.anilist.ReadingStore(java.io.File(Injekt.get<Application>().filesDir, "kumasync/read1.json"))

    private val engine = PaceEngine(
        scope,
        object : PaceStorage {
            override fun readAll() = prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k.toLongOrNull()?.to(it) } }.toMap()

            override fun write(key: Long, raw: String) = prefs.edit().putString(key.toString(), raw).apply()

            override fun backup(key: Long, raw: String, error: Throwable) {
                logcat(LogPriority.ERROR, error) { "Pace state $key unreadable, raw kept under bak_$key" }
                if (!prefs.contains("bak_$key")) prefs.edit().putString("bak_$key", raw).apply()
            }
        },
        object : PaceRemote {
            override fun cached(mediaId: Long) = library.get(mediaId)?.progress

            override suspend fun live(mediaId: Long) = library.liveProgress(mediaId)

            override suspend fun set(mediaId: Long, chapter: Int) = library.setChapter(mediaId, chapter)
        },
        reading,
    )

    val loaded get() = engine.loaded

    val sending get() = engine.sending

    val all: StateFlow<Map<Long, PaceState>> get() = engine.all

    val now: StateFlow<Long> get() = engine.now

    fun refreshNow() = engine.refreshNow()

    suspend fun keyOf(mangaId: Long): Long {
        loaded.await()
        val prefs = Injekt.get<eu.kanade.domain.ui.UiPreferences>()
        return prefs.chapterTitle(mangaId).get().lineSequence().first().toLongOrNull() ?: library.mediaId(mangaId) ?: -mangaId
    }

    fun of(key: Long): PaceState = engine.of(key)

    fun update(key: Long, change: (PaceState) -> PaceState) = engine.update(key, change)

    private fun onMain(report: (String?) -> Unit): (String?) -> Unit = { text -> scope.launch(Dispatchers.Main) { report(text) } }

    fun step(key: Long, mediaId: Long, delta: Int, report: (String?) -> Unit) = engine.step(key, mediaId, delta, report = onMain(report))

    fun stop(key: Long, mangaId: Long, mediaId: Long?, chapterId: Long, volume: Int, order: Int, page: Int): Boolean =
        engine.stop(key, mangaId, mediaId, chapterId, volume, order, page)

    fun unstop(key: Long) = engine.unstop(key)

    suspend fun flush(key: Long, mediaId: Long) = engine.flush(key, mediaId)

    suspend fun flushAll() = engine.flushAll()

    fun saveNote(key: Long, chapter: Int, volume: Int, text: String) = engine.saveNote(key, chapter, volume, text)

    fun editNote(key: Long, chapter: Int, text: String) = engine.editNote(key, chapter, text)

    fun previouslySeen(key: Long) = engine.previouslySeen(key)

    fun toggle(key: Long, on: Boolean) = engine.toggle(key, on)

    fun setCadence(key: Long, c: Cadence, enable: Boolean) = engine.setCadence(key, c, enable)

    suspend fun detect(key: Long, entry: AniListLibraryEntry) {
        if (!PaceLogic.lookAgain(of(key), !synchronized(lookedRun) { lookedRun.add(key) })) return
        val found = runCatching { MangaUpdates().series(entry) }
        if (found.isFailure) {
            synchronized(lookedRun) { lookedRun.remove(key) }
            found.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        }
        val series = found.getOrNull()
        val names = series?.magazines.orEmpty()
        val table = Magazines.find(names)?.second
        val official = if (table == null && of(key).cadence == null && entry.mediaStatus != "FINISHED") official(key, entry.mediaId) else null
        val releases = if (table != null || official != null || series == null || of(key).cadence != null) {
            emptyList()
        } else {
            runCatching { MangaUpdates().chapterReleases(series.candidate.seriesId) }
                .onFailure { e -> if (e is kotlinx.coroutines.CancellationException) throw e }
                .getOrNull().orEmpty()
        }
        update(key) {
            it.copy(
                looked = true,
                magazine = official?.site ?: Magazines.name(names),
                cadence = it.cadence ?: table ?: official?.cadence,
                suggestedDays = PaceLogic.estimate(releases, LocalDate.now()) ?: 7,
                guessDay = official?.guessDay ?: it.guessDay,
            )
        }
    }

    private suspend fun official(key: Long, mediaId: Long): OfficialPace.Found? = try {
        reads.withLock { OfficialPace.find(library.officialLinks(mediaId), LocalDate.now(), ::read) }
    } catch (e: CancellationException) {
        synchronized(lookedRun) { lookedRun.remove(key) }
        throw e
    } catch (e: Exception) {
        logcat(LogPriority.WARN, e) { "Official page of $mediaId not read" }
        null
    }

    private suspend fun read(url: String): String {
        delay(READ_GAP_MS)
        return site.newCall(GET(url).newBuilder().header("User-Agent", VolumeCovers.USER_AGENT).build()).awaitSuccess().use { withIOContext { it.body.string() } }
    }

    private const val READ_GAP_MS = 1_000L

    fun completeIf(key: Long, finished: Boolean) = engine.completeIf(key, finished)
}
