package eu.kanade.tachiyomi.ui.glass.title

import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.source.online.all.chapterName
import eu.kanade.tachiyomi.source.online.all.orderedChapterSources
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.atomic.AtomicBoolean

internal object ChapterNews {
    private const val EVERY_MS = 6 * 60 * 60 * 1000L
    val marks = MutableStateFlow<Set<Long>>(emptySet())
    private val running = AtomicBoolean()
    private val prefs get() = Injekt.get<UiPreferences>()

    fun isNew(seen: String, latest: String): Boolean {
        val before = seen.toDoubleOrNull() ?: return false
        val now = latest.toDoubleOrNull() ?: return false
        return now > before
    }

    private fun titles() = prefs.chapterTitles().get().mapNotNull { it.toLongOrNull() }

    private fun load() {
        marks.value = titles().filter { isNew(prefs.chapterSeen(it).get(), prefs.chapterLatest(it).get()) }.toSet()
    }

    fun seen(mediaId: Long, highest: Double) {
        val number = (Math.round(highest * 1000) / 1000.0).toString()
        prefs.chapterTitles().let { it.set(it.get() + mediaId.toString()) }
        prefs.chapterSeen(mediaId).set(number)
        prefs.chapterLatest(mediaId).set(number)
        marks.update { it - mediaId }
    }

    suspend fun check(now: Long = System.currentTimeMillis()) = withIOContext {
        load()
        val checkedAt = prefs.chapterCheckedAt()
        if (now - checkedAt.get() < EVERY_MS || !running.compareAndSet(false, true)) return@withIOContext
        try {
            Injekt.get<SourceManager>().isInitialized.first { it }
            val repository = Injekt.get<ChapterRepository>()
            val ordered = orderedChapterSources(prefs.chapterSourceOrder().get())
            if (ordered.isEmpty()) return@withIOContext
            var tried = 0
            var answered = 0
            for (mediaId in titles()) {
                try {
                    val started = prefs.chapterMangas(mediaId).get().mapNotNull { it.toLongOrNull() }
                        .any { id -> repository.getChapterByMangaId(id).any { it.read || it.lastPageRead > 0 } }
                    if (!started) continue
                    val pick = ChapterPick.read(prefs.chapterPick(mediaId).get())
                    val (source, series) = ordered.filter { pick == null || it.chapterName == pick.source }
                        .firstNotNullOfOrNull { source -> knownSeries(mediaId, source)?.let { source to it } } ?: continue
                    tried++
                    val list = sourceChapters(source, series)
                    answered++
                    val highest = list.maxOfOrNull { it.chapter_number.toDouble() } ?: continue
                    prefs.chapterLatest(mediaId).set((Math.round(highest * 1000) / 1000.0).toString())
                    delay(1500)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            if (tried == 0 || answered > 0) checkedAt.set(now)
            load()
        } finally {
            running.set(false)
        }
    }
}
