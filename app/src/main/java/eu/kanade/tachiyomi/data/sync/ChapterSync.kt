package eu.kanade.tachiyomi.data.sync

import android.app.Application
import chimahon.settings.SharedChapters
import chimahon.srs.SyncTrigger
import eu.kanade.domain.ui.UiPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.repository.ChapterRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.math.abs

object ChapterSync {
    @Volatile var mine: Map<Long, SharedChapters.Title>? = null
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var pending: Job? = null
    private val prefs get() = Injekt.get<UiPreferences>()
    private val repository get() = Injekt.get<ChapterRepository>()

    private fun number(chapter: Chapter) = Math.round(chapter.chapterNumber * 1000) / 1000.0

    private fun at(chapter: Chapter) = chapter.lastModifiedAt * 1000

    private fun copies(mediaId: Long) = prefs.chapterMangas(mediaId).get().mapNotNull { it.toLongOrNull() }

    fun readMarks(saved: String): Map<Double, Long> = saved.split(';').mapNotNull {
        val number = it.substringBefore('=').toDoubleOrNull() ?: return@mapNotNull null
        val time = it.substringAfter('=', "").toLongOrNull() ?: return@mapNotNull null
        number to time
    }.toMap()

    fun saveMarks(marks: Map<Double, Long>) = marks.entries.joinToString(";") { "${it.key}=${it.value}" }

    fun marked(mediaId: Long, number: Double, read: Boolean, now: Long = System.currentTimeMillis()) {
        val saved = prefs.chapterMarks(mediaId)
        saved.set(saveMarks(readMarks(saved.get()) + (number to if (read) now else -now)))
        changed()
    }

    fun title(
        chapters: List<Chapter>,
        pick: String,
        pickedAt: Long,
        marks: Map<Double, Long> = emptyMap(),
        since: Long = 0,
    ): SharedChapters.Title? {
        val numbered = chapters.filter { it.chapterNumber >= 0 }
        val read = numbered.filter { it.read }.map(::number)
        val pages = numbered.filter { !it.read && it.lastPageRead > 0 }
            .groupBy(::number).mapValues { (_, same) ->
                val newest = same.maxWith(compareBy<Chapter> { at(it) }.thenBy { it.lastPageRead })
                SharedChapters.Page(newest.lastPageRead.toInt(), at(newest))
            }
            .filterKeys { it !in read }
        if (read.isEmpty() && pages.isEmpty() && pickedAt == 0L && marks.isEmpty() && since == 0L) return null
        return SharedChapters.Title(SharedChapters.ranges(read), pages, pick, pickedAt, marks, since)
    }

    fun updates(
        chapters: List<Chapter>,
        others: List<SharedChapters.Title>,
        own: Map<Double, Long> = emptyMap(),
    ): List<ChapterUpdate> =
        chapters.filter { it.chapterNumber >= 0 }.mapNotNull { chapter ->
            val n = number(chapter)
            val verdict = SharedChapters.verdict(others, n, own[n])
            val read = verdict?.let { it > 0 } ?: (chapter.read || others.any { SharedChapters.has(it.read, n) })
            val page = SharedChapters.page(others, n)
            when {
                read != chapter.read && verdict != null && at(chapter) > abs(verdict) -> null
                read != chapter.read -> ChapterUpdate(chapter.id, read = read, lastPageRead = if (read) null else 0)
                !read && page != null && page.at > at(chapter) && page.page.toLong() != chapter.lastPageRead ->
                    ChapterUpdate(chapter.id, lastPageRead = page.page.toLong())
                else -> null
            }
        }

    fun ownMarks(
        chapters: List<Chapter>,
        others: List<SharedChapters.Title>,
        own: Map<Double, Long>,
    ): Map<Double, Long> = own + chapters.filter { it.chapterNumber >= 0 }.groupBy(::number).mapNotNull { (n, same) ->
        val verdict = SharedChapters.verdict(others, n, own[n]) ?: return@mapNotNull null
        val read = same.any { it.read }
        val changed = same.maxOf(::at)
        if (read != (verdict > 0) && changed > abs(verdict)) n to (if (read) changed else -changed) else null
    }

    fun changed() {
        pending?.cancel()
        pending = scope.launch {
            delay(3000)
            snapshot()
        }
    }

    suspend fun snapshot() = lock.withLock {
        val parts = SharedChapters.merged(HomeShare.chapterParts())
        val now = prefs.chapterTitles().get().mapNotNull { it.toLongOrNull() }.mapNotNull { mediaId ->
            val chapters = copies(mediaId).flatMap { repository.getChapterByMangaId(it) }
            val since = prefs.chapterSince(mediaId).get()
            val saved = prefs.chapterMarks(mediaId)
            val before = readMarks(saved.get())
            val marks = ownMarks(chapters, SharedChapters.current(parts[mediaId].orEmpty(), since), before)
            if (marks != before) saved.set(saveMarks(marks))
            title(chapters, prefs.chapterPick(mediaId).get(), prefs.chapterPickedAt(mediaId).get(), marks, since)
                ?.let { mediaId to it }
        }.toMap()
        val before = mine
        mine = now
        if (before != null && before != now) SyncTrigger.quick(Injekt.get<Application>(), "chapters changed")
    }

    suspend fun take(parts: Collection<Map<Long, SharedChapters.Title>>, only: Long? = null) = lock.withLock {
        var moved = false
        for ((mediaId, all) in SharedChapters.merged(parts)) {
            if (only != null && mediaId != only) continue
            val newest = SharedChapters.pick(all)
            val pickedAt = prefs.chapterPickedAt(mediaId)
            if (newest != null && newest.pickedAt > pickedAt.get()) {
                if (newest.pick.isEmpty()) prefs.chapterPick(mediaId).delete() else prefs.chapterPick(mediaId).set(newest.pick)
                pickedAt.set(newest.pickedAt)
                moved = true
            }
            val since = prefs.chapterSince(mediaId)
            val others = SharedChapters.current(all, since.get())
            val theirs = others.firstOrNull()?.since ?: 0
            if (theirs > since.get()) {
                since.set(theirs)
                prefs.chapterMangas(mediaId).delete()
                prefs.chapterMarks(mediaId).delete()
                moved = true
            }
            val own = readMarks(prefs.chapterMarks(mediaId).get())
            val changes = copies(mediaId).flatMap { updates(repository.getChapterByMangaId(it), others, own) }
            if (changes.isNotEmpty()) {
                repository.updateAll(changes)
                moved = true
            }
        }
        if (moved) changed()
    }

    fun start() {
        scope.launch {
            snapshot()
            HomeShare.recorded.collect { take(HomeShare.chapterParts()) }
        }
    }
}
