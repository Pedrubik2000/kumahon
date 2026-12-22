package eu.kanade.tachiyomi.data.sync

import android.app.Application
import chimahon.settings.SharedChapters
import chimahon.settings.SharedChapters.Page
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
    const val READ = -1

    @Volatile var mine: Map<Long, SharedChapters.Title>? = null
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var pending: Job? = null
    private val prefs get() = Injekt.get<UiPreferences>()
    private val repository get() = Injekt.get<ChapterRepository>()

    private fun rounded(number: Double) = Math.round(number * 1000) / 1000.0

    private fun number(chapter: Chapter) = rounded(chapter.chapterNumber)

    private fun copies(mediaId: Long) = prefs.chapterMangas(mediaId).get().mapNotNull { it.toLongOrNull() }

    fun readMarks(saved: String): Map<Double, Long> = saved.split(';').mapNotNull {
        val number = it.substringBefore('=').toDoubleOrNull() ?: return@mapNotNull null
        val time = it.substringAfter('=', "").toLongOrNull() ?: return@mapNotNull null
        number to time
    }.toMap()

    fun saveMarks(marks: Map<Double, Long>) = marks.entries.joinToString(";") { "${it.key}=${it.value}" }

    fun readTimes(saved: String): Map<Double, Page> = saved.split(';').mapNotNull {
        val number = it.substringBefore('=').toDoubleOrNull() ?: return@mapNotNull null
        val page = it.substringAfter('=', "").substringBefore(':').toIntOrNull() ?: return@mapNotNull null
        val time = it.substringAfter(':', "").toLongOrNull() ?: return@mapNotNull null
        number to Page(page, time)
    }.toMap()

    fun saveTimes(times: Map<Double, Page>) = times.entries.joinToString(";") { "${it.key}=${it.value.page}:${it.value.at}" }

    @Synchronized
    private fun time(mediaId: Long, number: Double, page: Page) {
        val saved = prefs.chapterTimes(mediaId)
        saved.set(saveTimes(readTimes(saved.get()) + (number to page)))
    }

    @Synchronized
    fun marked(mediaId: Long, number: Double, read: Boolean, now: Long = System.currentTimeMillis()) {
        val saved = prefs.chapterMarks(mediaId)
        saved.set(saveMarks(readMarks(saved.get()) + (number to if (read) now else -now)))
        changed()
    }

    fun turned(mangaId: Long, number: Double, page: Int, read: Boolean, now: Long = System.currentTimeMillis()) {
        val mediaId = prefs.chapterTitle(mangaId).get().lineSequence().first().toLongOrNull() ?: return
        if (number >= 0) time(mediaId, rounded(number), Page(if (read) READ else page, now))
        changed()
    }

    fun title(
        chapters: List<Chapter>,
        pick: String,
        pickedAt: Long,
        marks: Map<Double, Long> = emptyMap(),
        since: Long = 0,
        times: Map<Double, Page> = emptyMap(),
    ): SharedChapters.Title? {
        val numbered = chapters.filter { it.chapterNumber >= 0 }
        val read = numbered.filter { it.read }.map(::number)
        val pages = numbered.filter { !it.read && it.lastPageRead > 0 }
            .groupBy(::number).mapValues { (n, same) ->
                val timed = times[n]?.takeIf { time -> same.any { it.lastPageRead.toInt() == time.page } }
                timed ?: Page(same.maxOf { it.lastPageRead.toInt() }, 0)
            }
            .filterKeys { it !in read }
        if (read.isEmpty() && pages.isEmpty() && pickedAt == 0L && marks.isEmpty() && since == 0L) return null
        return SharedChapters.Title(SharedChapters.ranges(read), pages, pick, pickedAt, marks, since)
    }

    private fun readAt(times: Map<Double, Page>, number: Double) = times[number]?.takeIf { it.page == READ }?.at ?: 0

    fun updates(
        chapters: List<Chapter>,
        others: List<SharedChapters.Title>,
        own: Map<Double, Long> = emptyMap(),
        times: Map<Double, Page> = emptyMap(),
    ): List<ChapterUpdate> =
        chapters.filter { it.chapterNumber >= 0 }.mapNotNull { chapter ->
            val n = number(chapter)
            val verdict = SharedChapters.verdict(others, n, own[n])
            val read = verdict?.let { it > 0 } ?: (chapter.read || others.any { SharedChapters.has(it.read, n) })
            val page = SharedChapters.page(others, n)
            val mine = times[n]?.takeIf { it.page != READ }?.at ?: 0
            when {
                read != chapter.read && verdict != null && chapter.read && readAt(times, n) > abs(verdict) -> null
                read != chapter.read -> ChapterUpdate(chapter.id, read = read, lastPageRead = if (read) null else 0)
                read || page == null || page.page.toLong() == chapter.lastPageRead -> null
                page.at > mine || (page.at == 0L && mine == 0L && page.page > chapter.lastPageRead) ->
                    ChapterUpdate(chapter.id, lastPageRead = page.page.toLong())
                else -> null
            }
        }

    fun ownMarks(
        chapters: List<Chapter>,
        others: List<SharedChapters.Title>,
        own: Map<Double, Long>,
        times: Map<Double, Page>,
    ): Map<Double, Long> = own + chapters.filter { it.chapterNumber >= 0 && it.read }.map(::number).distinct().mapNotNull { n ->
        val verdict = SharedChapters.verdict(others, n, own[n]) ?: return@mapNotNull null
        val at = readAt(times, n)
        if (verdict < 0 && at > abs(verdict)) n to at else null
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
            val times = readTimes(prefs.chapterTimes(mediaId).get())
            val marks = ownMarks(chapters, SharedChapters.current(parts[mediaId].orEmpty(), since), before, times)
            if (marks != before) saved.set(saveMarks(marks))
            title(chapters, prefs.chapterPick(mediaId).get(), prefs.chapterPickedAt(mediaId).get(), marks, since, times)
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
                prefs.chapterTimes(mediaId).delete()
                moved = true
            }
            val own = readMarks(prefs.chapterMarks(mediaId).get())
            val times = readTimes(prefs.chapterTimes(mediaId).get())
            val chapters = copies(mediaId).flatMap { repository.getChapterByMangaId(it) }
            val changes = updates(chapters, others, own, times)
            if (changes.isEmpty()) continue
            repository.updateAll(changes)
            val numbers = chapters.associate { it.id to number(it) }
            changes.filter { it.read == null }.forEach { change ->
                val n = numbers.getValue(change.id)
                SharedChapters.page(others, n)?.takeIf { it.at > 0 }?.let { time(mediaId, n, it) }
            }
            moved = true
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
