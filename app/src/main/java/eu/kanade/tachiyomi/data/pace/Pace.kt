package eu.kanade.tachiyomi.data.pace

import chimahon.anilist.AniListLibraryEntry
import android.app.Application
import android.content.Context
import chimahon.anilist.Cadence
import chimahon.anilist.Magazines
import chimahon.anilist.PaceLogic
import chimahon.anilist.PaceNote
import chimahon.anilist.PaceState
import eu.kanade.tachiyomi.data.anilist.AniListLibrary
import eu.kanade.tachiyomi.data.mangaupdates.MangaUpdates
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Instant
import java.time.ZoneId

object Pace {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val prefs by lazy { Injekt.get<Application>().getSharedPreferences("kumahon_pace_v2", Context.MODE_PRIVATE) }

    private val lock = Any()

    private val early = ArrayList<Pair<Long, (PaceState) -> PaceState>>()

    private val lookedRun = HashSet<Long>()

    private val state = MutableStateFlow<Map<Long, PaceState>>(emptyMap())

    val loaded = CompletableDeferred<Unit>()

    val sending = MutableStateFlow(emptySet<Long>())

    val all: StateFlow<Map<Long, PaceState>> get() = state

    private val tick = MutableStateFlow(System.currentTimeMillis())

    val now: StateFlow<Long> get() = tick

    fun refreshNow() {
        tick.value = System.currentTimeMillis()
    }

    init {
        scope.launch {
            state.collectLatest { m ->
                while (true) {
                    val n = System.currentTimeMillis()
                    val next = PaceLogic.nextTick(m.values, n) ?: break
                    delay(next - n + 100)
                    tick.value = System.currentTimeMillis()
                }
            }
        }
        scope.launch {
            val read = mutableMapOf<Long, PaceState>()
            try {
                prefs.all.forEach { (k, v) ->
                    val id = k.toLongOrNull() ?: return@forEach
                    val raw = v as? String ?: return@forEach
                    runCatching { json.decodeFromString<PaceState>(raw) }
                        .onSuccess { read[id] = it }
                        .onFailure {
                            logcat(LogPriority.ERROR, it) { "Pace state $id unreadable, raw kept under bak_$id" }
                            if (!prefs.contains("bak_$k")) prefs.edit().putString("bak_$k", raw).apply()
                        }
                }
            } finally {
                synchronized(lock) {
                    state.update { read + it }
                    early.forEach { (k, change) -> commit(k, change) }
                    early.clear()
                    loaded.complete(Unit)
                }
            }
        }
    }

    private val library get() = Injekt.get<AniListLibrary>()

    suspend fun keyOf(mangaId: Long): Long {
        loaded.await()
        return library.mediaId(mangaId) ?: -mangaId
    }

    fun of(key: Long): PaceState = state.value[key] ?: PaceState()

    fun update(key: Long, change: (PaceState) -> PaceState) {
        synchronized(lock) {
            if (loaded.isCompleted) commit(key, change) else early.add(key to change)
        }
    }

    private fun commit(key: Long, change: (PaceState) -> PaceState) {
        val next = change(of(key))
        state.value = state.value + (key to next)
        tick.value = System.currentTimeMillis()
        prefs.edit().putString(key.toString(), json.encodeToString(next)).apply()
    }

    private suspend fun onMain(report: (String?) -> Unit, text: String?) = withContext(Dispatchers.Main) { report(text) }

    fun press(key: Long, mangaId: Long, mediaId: Long?, chapterId: Long, volume: Int, order: Int, page: Int, report: (String?) -> Unit): Boolean {
        val s = of(key)
        val now = System.currentTimeMillis()
        if (s.locked(now)) return false
        synchronized(this) {
            if (key in sending.value) return false
            sending.update { it + key }
        }
        val cached = mediaId?.let { library.get(it)?.progress } ?: 0
        val prev = PaceLogic.base(cached, s.pending, null)
        val to = prev + 1
        val cadence = s.cadence.takeIf { s.on }
        update(key) {
            val marked = it.copy(pending = to, pendingForce = false, chapterDone = to, prevProgress = prev)
            if (cadence == null) {
                marked
            } else {
                val at = PaceLogic.unlockAt(Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()), cadence)
                marked.copy(
                    lockUntil = at.toInstant().toEpochMilli(),
                    markChapter = chapterId,
                    markVolume = volume,
                    markOrder = order,
                    markManga = mangaId,
                    markPage = page,
                    plusOneAt = now,
                    notes = PaceLogic.withNote(it.notes, PaceNote(to, volume, "", now)),
                )
            }
        }
        scope.launch {
            try {
                val live = mediaId?.let { library.liveProgress(it) }
                val base = PaceLogic.base(cached, s.pending, live)
                if (base != prev) {
                    update(key) {
                        it.copy(
                            pending = base + 1,
                            chapterDone = base + 1,
                            prevProgress = base,
                            notes = it.notes.map { n -> if (n.chapter == to && cadence != null) n.copy(chapter = base + 1) else n },
                        )
                    }
                }
                val sent = mediaId != null && library.setChapter(mediaId, base + 1)
                if (sent) update(key) { if (it.pending == base + 1) it.copy(pending = null) else it }
                onMain(report, if (!sent) "Saved here, AniList later" else if (cadence == null) "Chapter ${base + 1} marked" else null)
            } finally {
                sending.update { it - key }
            }
        }
        return true
    }

    fun setChapter(key: Long, mediaId: Long, to: Int, report: (String?) -> Unit) {
        update(key) { it.copy(pending = to, pendingForce = true) }
        scope.launch { onMain(report, if (write(key, mediaId, to)) null else "Saved here, AniList later") }
    }

    private suspend fun write(key: Long, mediaId: Long, to: Int): Boolean {
        val sent = library.setChapter(mediaId, to)
        if (sent) update(key) { if (it.pending == to) it.copy(pending = null, pendingForce = false) else it }
        return sent
    }

    suspend fun flush(key: Long, mediaId: Long) {
        val s = of(key)
        val pending = s.pending ?: return
        if (s.pendingForce) {
            write(key, mediaId, pending)
            return
        }
        val live = library.liveProgress(mediaId) ?: return
        if (live >= pending) update(key) { if (it.pending == pending) it.copy(pending = null) else it } else write(key, mediaId, pending)
    }

    suspend fun flushAll() {
        loaded.await()
        state.value.filter { (key, s) -> key > 0 && s.pending != null }.keys.forEach { flush(it, it) }
    }

    fun saveNote(key: Long, text: String) =
        update(key) {
            val note = PaceNote(it.chapterDone, it.markVolume, text.trim(), System.currentTimeMillis())
            it.copy(notes = PaceLogic.withNote(it.notes, note))
        }

    fun editNote(key: Long, chapter: Int, text: String) =
        update(key) { it.copy(notes = it.notes.map { n -> if (n.chapter == chapter) n.copy(text = text) else n }) }

    fun undo(key: Long, mediaId: Long?) {
        if (key in sending.value) return
        val s = of(key)
        update(key) {
            it.copy(lockUntil = 0, plusOneAt = 0, pending = s.prevProgress, pendingForce = true, notes = it.notes.filterNot { n -> n.chapter == s.chapterDone })
        }
        if (mediaId != null) scope.launch { write(key, mediaId, s.prevProgress) }
    }

    fun previouslySeen(key: Long) = update(key) { it.copy(lockUntil = 0) }

    fun toggle(key: Long, on: Boolean) =
        update(key) { if (it.locked(System.currentTimeMillis())) it else it.copy(on = on && it.cadence?.ready == true, complete = false, lockUntil = 0, plusOneAt = 0) }

    fun setCadence(key: Long, c: Cadence) = update(key) { it.copy(cadence = c) }

    suspend fun detect(key: Long, entry: AniListLibraryEntry) {
        if (!PaceLogic.lookAgain(of(key), !synchronized(lookedRun) { lookedRun.add(key) })) return
        val found = runCatching { MangaUpdates().series(entry) }
        if (found.isFailure) {
            synchronized(lookedRun) { lookedRun.remove(key) }
            return
        }
        val series = found.getOrNull()
        val names = series?.magazines.orEmpty()
        val match = Magazines.find(names)?.second ?: series?.let { mu ->
            runCatching { PaceLogic.fromDates(MangaUpdates().releaseDates(mu.candidate.seriesId)) }
                .onFailure { e -> if (e is kotlinx.coroutines.CancellationException) throw e }
                .getOrNull()
        }
        update(key) {
            it.copy(
                looked = true,
                magazine = Magazines.name(names),
                cadence = it.cadence ?: match,
            )
        }
    }

    fun completeIf(key: Long, finished: Boolean) {
        if (finished && of(key).on) update(key) { it.copy(on = false, complete = true, lockUntil = 0, plusOneAt = 0) }
    }
}
