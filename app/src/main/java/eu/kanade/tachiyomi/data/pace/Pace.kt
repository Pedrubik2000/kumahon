package eu.kanade.tachiyomi.data.pace

import android.app.Application
import android.content.Context
import eu.kanade.tachiyomi.data.anilist.AniListLibrary
import eu.kanade.tachiyomi.data.mangaupdates.MangaUpdates
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Instant
import java.time.ZoneId

/**
 * Magazine pace and chapter notes per local manga id, one JSON text each in the app's own SharedPreferences
 * ("kumahon_pace"): no database change, survives updates and restarts; not in backups.
 */
object Pace {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val prefs by lazy { Injekt.get<Application>().getSharedPreferences("kumahon_pace", Context.MODE_PRIVATE) }

    private val state: MutableStateFlow<Map<Long, PaceState>> by lazy {
        MutableStateFlow(
            prefs.all.mapNotNull { (key, value) ->
                val id = key.toLongOrNull() ?: return@mapNotNull null
                runCatching { json.decodeFromString<PaceState>(value as String) }.getOrNull()?.let { id to it }
            }.toMap(),
        )
    }

    val all: StateFlow<Map<Long, PaceState>> get() = state

    fun of(mangaId: Long): PaceState = state.value[mangaId] ?: PaceState()

    @Synchronized
    fun update(mangaId: Long, change: (PaceState) -> PaceState) {
        val next = change(of(mangaId))
        state.value = state.value + (mangaId to next)
        prefs.edit().putString(mangaId.toString(), json.encodeToString(next)).apply()
    }

    private val library get() = Injekt.get<AniListLibrary>()

    /** The AniList chapter (not volume) count: one not sent yet, else the list entry's. */
    fun chapter(mangaId: Long, entry: AniListLibrary.Entry?): Int = of(mangaId).pending ?: entry?.progress ?: 0

    /** Writes the AniList chapter; false = offline, kept here until [flush]. */
    suspend fun setChapter(mangaId: Long, mediaId: Long, to: Int): Boolean {
        update(mangaId) { it.copy(pending = to) }
        val sent = library.setChapter(mediaId, to)
        if (sent) update(mangaId) { if (it.pending == to) it.copy(pending = null) else it }
        return sent
    }

    suspend fun flush(mangaId: Long, mediaId: Long) {
        of(mangaId).pending?.let { setChapter(mangaId, mediaId, it) }
    }

    fun saveNote(mangaId: Long, chapter: Int, volume: Int, text: String) =
        update(mangaId) { it.copy(notes = PaceLogic.withNote(it.notes, PaceNote(chapter, volume, text.trim(), System.currentTimeMillis()))) }

    fun editNote(mangaId: Long, chapter: Int, text: String) =
        update(mangaId) { it.copy(notes = it.notes.map { n -> if (n.chapter == chapter) n.copy(text = text) else n }) }

    /** The lock after a +1 on [chapterId] (volume [volume], page [page]) from AniList chapter [prev]. */
    fun lock(mangaId: Long, chapterId: Long, volume: Int, page: Int, prev: Int) {
        val now = System.currentTimeMillis()
        val cadence = of(mangaId).cadence ?: return
        val at = PaceLogic.unlockAt(Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()), cadence)
        update(mangaId) {
            it.copy(lockUntil = at.toInstant().toEpochMilli(), markChapter = chapterId, markVolume = volume, markPage = page, plusOneAt = now, prevProgress = prev)
        }
    }

    suspend fun undo(mangaId: Long, mediaId: Long) {
        val s = of(mangaId)
        update(mangaId) { it.copy(lockUntil = 0, plusOneAt = 0, notes = it.notes.filterNot { n -> n.chapter == s.prevProgress + 1 }) }
        setChapter(mangaId, mediaId, s.prevProgress)
    }

    fun previouslySeen(mangaId: Long) = update(mangaId) { it.copy(lockUntil = 0) }

    fun toggle(mangaId: Long, on: Boolean) = update(mangaId) { if (it.locked(System.currentTimeMillis())) it else it.copy(on = on && it.cadence != null, complete = false) }

    fun setCadence(mangaId: Long, c: Cadence) = update(mangaId) { it.copy(cadence = c.copy(anchor = PaceLogic.anchorFor(java.time.LocalDate.now(), c.day))) }

    /** Reads the magazine from MangaUpdates once and fills the speed from the table. */
    suspend fun detect(mangaId: Long, entry: AniListLibrary.Entry) {
        if (of(mangaId).looked) return
        val found = runCatching { MangaUpdates().series(entry) }
        if (found.isFailure) return
        val names = found.getOrNull()?.magazines.orEmpty()
        val cadence = Magazines.lookup(names)
        update(mangaId) {
            it.copy(
                looked = true,
                magazine = Magazines.name(names),
                cadence = it.cadence ?: cadence?.copy(anchor = PaceLogic.anchorFor(java.time.LocalDate.now(), cadence.day)),
            )
        }
    }

    /** Finished on AniList and its last volume is in hand: the pace ends. */
    fun completeIf(mangaId: Long, finished: Boolean) {
        if (finished && of(mangaId).on) update(mangaId) { it.copy(on = false, complete = true, lockUntil = 0) }
    }
}
