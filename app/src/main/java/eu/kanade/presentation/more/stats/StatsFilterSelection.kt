package eu.kanade.presentation.more.stats

internal inline fun <reified T : Enum<T>> Set<String>.decodePersistedStatsFilterSelection(
    noMatchFallback: T,
): Set<T> {
    if (isEmpty()) return emptySet()
    return mapNotNullTo(linkedSetOf()) { value ->
        runCatching { enumValueOf<T>(value) }.getOrNull()
    }.ifEmpty { setOf(noMatchFallback) }
}
