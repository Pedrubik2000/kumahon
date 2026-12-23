package chimahon.anilist

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId

interface PaceStorage {
    fun readAll(): Map<Long, String>
    fun write(key: Long, raw: String)
    fun backup(key: Long, raw: String, error: Throwable)
}

interface PaceRemote {
    fun cached(mediaId: Long): Int?
    suspend fun live(mediaId: Long): Int?
    suspend fun set(mediaId: Long, chapter: Int): Boolean
}

class PaceEngine(private val scope: CoroutineScope, private val storage: PaceStorage, private val remote: PaceRemote, val reading: ReadingStore? = null) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val lock = Any()

    private val steps = HashMap<Long, Job>()

    private val early = ArrayList<Pair<Long, (PaceState) -> PaceState>>()

    private val state = MutableStateFlow<Map<Long, PaceState>>(emptyMap())

    private val tick = MutableStateFlow(System.currentTimeMillis())

    val loaded = CompletableDeferred<Unit>()

    val sending = MutableStateFlow(emptySet<Long>())

    val all: StateFlow<Map<Long, PaceState>> get() = state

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
                storage.readAll().forEach { (id, raw) ->
                    runCatching { json.decodeFromString<PaceState>(raw) }
                        .onSuccess { read[id] = it }
                        .onFailure { storage.backup(id, raw, it) }
                }
            } finally {
                synchronized(lock) {
                    state.update { read + it }
                    early.forEach { (k, change) -> commit(k, change) }
                    early.clear()
                    reading?.let { store ->
                        for ((key, s) in read) {
                            s.cadence?.let { store.cadence(key, it, seed = true) }
                            if (s.on) store.enabled(key, true, seed = true)
                        }
                        applyReading(store.titles.value)
                    }
                    loaded.complete(Unit)
                }
            }
        }
    }

    private fun applyReading(titles: Map<Long, ReadingTitle>) {
        state.value = state.value + titles.mapValues { (id, title) ->
            val old = of(id)
            old.copy(on = title.enabled ?: old.on, cadence = title.cadence ?: old.cadence, pauses = title.pauses, complete = false)
        }
        if (titles.values.any { it.pauses.isNotEmpty() }) refreshNow()
    }

    init {
        if (reading != null) scope.launch {
            loaded.await()
            reading.titles.collectLatest { synchronized(lock) { applyReading(reading.titles.value) } }
        }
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
        storage.write(key, json.encodeToString(next))
    }

    fun press(key: Long, mangaId: Long, mediaId: Long?, chapterId: Long, volume: Int, order: Int, page: Int, report: (String?) -> Unit): Boolean {
        val s = of(key)
        val now = System.currentTimeMillis()
        if (s.locked(now)) return false
        synchronized(this) {
            if (key in sending.value) return false
            sending.update { it + key }
        }
        val cached = mediaId?.let { remote.cached(it) } ?: 0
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
                val live = mediaId?.let { remote.live(it) }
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
                val sent = mediaId != null && remote.set(mediaId, base + 1)
                if (sent) update(key) { if (it.pending == base + 1) it.copy(pending = null) else it }
                report(if (!sent) "Saved here, AniList later" else if (cadence == null) "Chapter ${base + 1} marked" else null)
            } finally {
                sending.update { it - key }
            }
        }
        return true
    }

    fun setChapter(key: Long, mediaId: Long, to: Int, report: (String?) -> Unit) {
        update(key) { it.copy(pending = to, pendingForce = true) }
        scope.launch { report(if (write(key, mediaId, to)) null else "Saved here, AniList later") }
    }

    fun step(key: Long, mediaId: Long, delta: Int, waitMs: Long = PaceLogic.STEP_MS, report: (String?) -> Unit) {
        synchronized(steps) {
            val from = of(key).pending ?: remote.cached(mediaId) ?: 0
            val to = (from + delta).coerceAtLeast(0)
            if (to == from) return
            update(key) { it.copy(pending = to, pendingForce = true) }
            steps.remove(key)?.cancel()
            steps[key] = scope.launch {
                delay(waitMs)
                val value = of(key).pending ?: return@launch
                report(if (write(key, mediaId, value)) null else "Saved here, AniList later")
            }
        }
    }

    fun stop(key: Long, mangaId: Long, mediaId: Long?, chapterId: Long, volume: Int, order: Int, page: Int): Boolean {
        val s = of(key)
        val now = System.currentTimeMillis()
        val cadence = s.cadence?.takeIf { s.on && it.ready } ?: return false
        if (s.locked(now)) return false
        val chapter = s.pending ?: mediaId?.let { remote.cached(it) } ?: 0
        val at = PaceLogic.unlockAt(Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()), cadence)
        update(key) {
            it.copy(
                lockUntil = at.toInstant().toEpochMilli(),
                markChapter = chapterId,
                markVolume = volume,
                markOrder = order,
                markManga = mangaId,
                markPage = page,
                plusOneAt = now,
                chapterDone = chapter,
                prevProgress = chapter,
                notes = if (chapter <= 0 || it.notes.any { n -> n.chapter == chapter }) it.notes else it.notes + PaceNote(chapter, volume, "", now),
            )
        }
        return true
    }

    fun unstop(key: Long) =
        update(key) { s -> s.copy(lockUntil = 0, plusOneAt = 0, notes = s.notes.filterNot { it.chapter == s.chapterDone && it.text.isBlank() }) }

    fun saveNote(key: Long, chapter: Int, volume: Int, text: String) =
        update(key) { it.copy(notes = PaceLogic.withNote(it.notes, PaceNote(chapter, volume, text.trim(), System.currentTimeMillis()))) }

    private suspend fun write(key: Long, mediaId: Long, to: Int): Boolean {
        val sent = remote.set(mediaId, to)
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
        val live = remote.live(mediaId) ?: return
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

    fun toggle(key: Long, on: Boolean) {
        if (reading != null) {
            val state = of(key)
            if (state.locked(System.currentTimeMillis())) return
            val c = reading.title(key).cadence ?: state.cadence ?: state.offered.takeIf { on }
            if (on && c?.ready != true) return
            if (c != null) reading.cadence(key, c, seed = true)
            reading.enabled(key, on)
            return
        }
        update(key) { if (it.locked(System.currentTimeMillis())) it else it.copy(on = on && it.cadence?.ready == true, complete = false, lockUntil = 0, plusOneAt = 0) }

    }

    fun setCadence(key: Long, c: Cadence, enable: Boolean = false) {
        if (!c.ready || of(key).locked(System.currentTimeMillis())) return
        if (reading != null) {
            reading.cadence(key, c)
            if (enable) reading.enabled(key, true)
        } else {
            update(key) { it.copy(cadence = c, on = it.on || enable, complete = false) }
        }
    }

    fun completeIf(key: Long, finished: Boolean) {
        if (reading == null && finished && of(key).on) update(key) { it.copy(on = false, complete = true, lockUntil = 0, plusOneAt = 0) }
    }
}
