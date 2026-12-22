package eu.kanade.tachiyomi.source.online.all

import eu.kanade.tachiyomi.source.online.HttpSource

internal val HttpSource.chapterName: String
    get() = if (lang == "ja") name else "$name ($lang)"

internal val chapterSources: List<HttpSource>
    get() = ChapterExtensions.installed.value.flatMap { it.sources }

internal fun orderedChapterSources(saved: String, sources: List<HttpSource> = chapterSources): List<HttpSource> {
    val order = saved.split('\n').filter { it.isNotBlank() }
    return sources.sortedBy { source -> order.indexOf(source.chapterName).takeIf { it >= 0 } ?: Int.MAX_VALUE }
}
