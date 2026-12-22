package eu.kanade.tachiyomi.source.online.all

import eu.kanade.tachiyomi.source.online.HttpSource

interface ChapterSource

internal val chapterSources: List<HttpSource> by lazy {
    listOf(
        Klmanga(),
    )
}

internal fun orderedChapterSources(saved: String, sources: List<HttpSource> = chapterSources): List<HttpSource> {
    val order = saved.split('\n').filter { it.isNotBlank() }
    return sources.sortedBy { source -> order.indexOf(source.name).takeIf { it >= 0 } ?: Int.MAX_VALUE }
}
