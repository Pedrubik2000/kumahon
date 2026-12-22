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

object ChapterSync {
    @Volatile var mine: Map<Long, SharedChapters.Title>? = null
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var pending: Job? = null
    private val prefs get() = Injekt.get<UiPreferences>()
    private val repository get() = Injekt.get<ChapterRepository>()

    private fun number(chapter: Chapter) = Math.round(chapter.chapterNumber * 1000) / 1000.0

    private fun copies(mediaId: Long) = prefs.chapterMangas(mediaId).get().mapNotNull { it.toLongOrNull() }

    fun title(chapters: List<Chapter>, pick: String, pickedAt: Long): SharedChapters.Title? {
        val numbered = chapters.filter { it.chapterNumber >= 0 }
        val read = numbered.filter { it.read }.map(::number)
        val pages = numbered.filter { !it.read && it.lastPageRead > 0 }
            .groupBy(::number).mapValues { (_, same) -> same.maxOf { it.lastPageRead.toInt() } }
            .filterKeys { it !in read }
        if (read.isEmpty() && pages.isEmpty() && pickedAt == 0L) return null
        return SharedChapters.Title(SharedChapters.ranges(read), pages, pick, pickedAt)
    }

    fun updates(chapters: List<Chapter>, others: List<SharedChapters.Title>): List<ChapterUpdate> =
        chapters.filter { it.chapterNumber >= 0 && !it.read }.mapNotNull { chapter ->
            val n = number(chapter)
            val page = SharedChapters.page(others, n).toLong()
            when {
                SharedChapters.isRead(others, n) -> ChapterUpdate(chapter.id, read = true)
                page > chapter.lastPageRead -> ChapterUpdate(chapter.id, lastPageRead = page)
                else -> null
            }
        }

    fun changed() {
        pending?.cancel()
        pending = scope.launch {
            delay(3000)
            snapshot()
        }
    }

    suspend fun snapshot() = lock.withLock {
        val now = prefs.chapterTitles().get().mapNotNull { it.toLongOrNull() }.mapNotNull { mediaId ->
            val chapters = copies(mediaId).flatMap { repository.getChapterByMangaId(it) }
            title(chapters, prefs.chapterPick(mediaId).get(), prefs.chapterPickedAt(mediaId).get())?.let { mediaId to it }
        }.toMap()
        val before = mine
        mine = now
        if (before != null && before != now) SyncTrigger.quick(Injekt.get<Application>(), "chapters changed")
    }

    suspend fun take(parts: Collection<Map<Long, SharedChapters.Title>>, only: Long? = null) = lock.withLock {
        for ((mediaId, others) in SharedChapters.merged(parts)) {
            if (only != null && mediaId != only) continue
            val newest = SharedChapters.pick(others)
            val pickedAt = prefs.chapterPickedAt(mediaId)
            if (newest != null && newest.pickedAt > pickedAt.get()) {
                if (newest.pick.isEmpty()) prefs.chapterPick(mediaId).delete() else prefs.chapterPick(mediaId).set(newest.pick)
                pickedAt.set(newest.pickedAt)
            }
            val changes = copies(mediaId).flatMap { updates(repository.getChapterByMangaId(it), others) }
            if (changes.isNotEmpty()) repository.updateAll(changes)
        }
    }

    fun start() {
        scope.launch {
            snapshot()
            HomeShare.recorded.collect { take(HomeShare.chapterParts()) }
        }
    }
}
