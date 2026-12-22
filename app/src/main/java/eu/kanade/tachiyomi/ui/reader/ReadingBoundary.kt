package eu.kanade.tachiyomi.ui.reader

import chimahon.anilist.Boundary
import chimahon.anilist.Edition
import eu.kanade.tachiyomi.ui.reader.loader.ArchivePageLoader
import eu.kanade.tachiyomi.ui.reader.loader.DirectoryPageLoader
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.glass.title.number
import eu.kanade.tachiyomi.ui.glass.title.numberText
import tachiyomi.domain.chapter.model.Chapter

internal fun ReaderChapter.proof(n: Int): String? {
    when (val loader = pageLoader) {
        is ArchivePageLoader -> if (loader.ambiguous) return null
        is DirectoryPageLoader -> Unit
        else -> return null
    }
    val list = pages ?: return null
    return runCatching {
        Edition.prefix(n, list.size) { i ->
            checkNotNull(list[i].stream).invoke().use { it.readBytes() }
        }
    }.getOrNull()
}

internal fun Chapter.boundary(volumes: Map<Double, Int>, source: Long) =
    Boundary(volume = volumes[number] ?: 0, chapter = numberText(), source = source.toString())

internal fun Chapter.extra(volumes: Map<Double, Int>) =
    number <= 0 || number !in volumes && number % 1.0 == 0.5 && number - 0.5 in volumes && number < (volumes.keys.maxOrNull() ?: 0.0)
