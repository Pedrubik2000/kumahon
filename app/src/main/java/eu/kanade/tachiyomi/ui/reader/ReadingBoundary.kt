package eu.kanade.tachiyomi.ui.reader

import chimahon.anilist.Boundary
import chimahon.anilist.Edition
import eu.kanade.tachiyomi.ui.reader.loader.ArchivePageLoader
import eu.kanade.tachiyomi.ui.reader.loader.DirectoryPageLoader
import eu.kanade.tachiyomi.ui.reader.loader.EpubPageLoader
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.glass.title.number
import eu.kanade.tachiyomi.ui.glass.title.numberText
import tachiyomi.domain.chapter.model.Chapter

internal fun ReaderChapter.proof(n: Int, local: Boolean = false): String? {
    when (val loader = pageLoader) {
        is ArchivePageLoader -> if (!loader.unchanged() || loader.ambiguous && !local) return null
        is DirectoryPageLoader, is EpubPageLoader -> if (local) return null
        else -> return null
    }
    val list = pages ?: return null
    val hash = runCatching {
        Edition.prefix(n, list.size) { i ->
            checkNotNull(list[i].stream).invoke().use { it.readBytes() }
        }
    }.getOrNull()
    val archive = pageLoader as? ArchivePageLoader
    if (local) return archive?.localAnchor(hash ?: "page-$n")
    return hash.takeIf { archive?.unchanged() != false }
}

internal fun Chapter.boundary(volumes: Map<Double, Int>, source: Long) =
    Boundary(volume = volumes[number] ?: 0, chapter = numberText(), source = source.toString())

internal fun Chapter.extra(volumes: Map<Double, Int>) =
    number <= 0 || number !in volumes && number % 1.0 == 0.5 && number - 0.5 in volumes && number < (volumes.keys.maxOrNull() ?: 0.0)
