package eu.kanade.tachiyomi.ui.dictionary

import android.content.Context
import chimahon.DictionaryStyle
import chimahon.KanjiEntry
import chimahon.LookupResult
import chimahon.anki.AnkiProfile
import eu.kanade.tachiyomi.ui.dictionary.DictionaryPreferences
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

/** Represents one entry in the scrollable lookup-history tab bar shown inside the WebView. */
data class TabInfo(val label: String, val active: Boolean)

internal fun orderLookupResultsForDisplay(
    results: List<LookupResult>,
    profile: AnkiProfile,
    context: Context,
): List<LookupResult> {
    val series = chimahon.chardict.CharacterDictionary.seriesNames(context)
    return charactersFirst(dictionaryOrder(results, profile, context)) { g ->
        g.dictName in series && chimahon.chardict.CharacterEntry.card(g.glossary) != null
    }
}

private fun dictionaryOrder(results: List<LookupResult>, profile: AnkiProfile, context: Context): List<LookupResult> {
    val priorityMap = dictionaryPriorityMap(profile, context)
    val byFrequency = Injekt.get<DictionaryPreferences>().sortByFrequency().get()
    if (priorityMap.isEmpty() && !byFrequency) return results
    if (results.size <= 1) return results.map { it.withOrderedDictionaries(priorityMap) }
    return sortLookupResults(results.map { it.withOrderedDictionaries(priorityMap) }, byFrequency) {
        dictionaryPriority(priorityMap, it.term.glossaries.firstOrNull()?.dictName)
    }
}

internal fun charactersFirst(results: List<LookupResult>, isChar: (chimahon.GlossaryEntry) -> Boolean): List<LookupResult> {
    if (results.none { r -> r.term.glossaries.any(isChar) }) return results
    return results
        .map { r ->
            if (r.term.glossaries.any(isChar)) r.copy(term = r.term.copy(glossaries = r.term.glossaries.sortedByDescending(isChar).toTypedArray())) else r
        }
        .withIndex()
        .sortedWith(
            compareByDescending<IndexedValue<LookupResult>> { it.value.matched.length }
                .thenByDescending { it.value.term.glossaries.firstOrNull()?.let(isChar) == true }
                .thenBy { it.index },
        )
        .map { it.value }
}

/** Longest match first; then (if [byFrequency]) the best frequency rank, words with none last; then dictionary order, then the engine's order. */
internal fun sortLookupResults(results: List<LookupResult>, byFrequency: Boolean, dictOrder: (LookupResult) -> Int): List<LookupResult> =
    results.withIndex()
        .sortedWith(
            compareByDescending<IndexedValue<LookupResult>> { it.value.matched.length }
                .thenBy { if (byFrequency) bestFrequencyRank(it.value) else 0 }
                .thenBy { dictOrder(it.value) }
                .thenBy { it.index },
        )
        .map { it.value }

internal fun bestFrequencyRank(r: LookupResult): Int =
    r.term.frequencies.mapNotNull { e -> e.frequencies.firstOrNull()?.value?.takeIf { it > 0 } }.minOrNull() ?: Int.MAX_VALUE

private val dictionaryTitleCache = java.util.concurrent.ConcurrentHashMap<String, String>()

/** Invalidate the cached title for a single directory. Call when display name or index.json title changes. */
internal fun invalidateDictionaryTitle(dirName: String) {
    dictionaryTitleCache.remove(dirName)
}

internal fun getDictionaryTitle(context: Context, dirName: String): String {
    return dictionaryTitleCache.getOrPut(dirName) {
        // 1. Display name (user-set custom name, survives updates)
        val prefs = Injekt.get<DictionaryPreferences>()
        val displayName = prefs.getDisplayName(dirName)
        if (displayName != null) return@getOrPut displayName

        // 2. index.json title
        val dictionariesDir = File(context.getExternalFilesDir(null), "dictionaries")
        for (type in listOf("term", "frequency", "pitch", "kanji")) {
            val indexFile = File(File(dictionariesDir, type), "$dirName/index.json")
            if (indexFile.exists()) {
                try {
                    val json = indexFile.readText()
                    val title = org.json.JSONObject(json).optString("title", dirName)
                    if (title.isNotBlank()) return@getOrPut title
                } catch (_: Exception) {
                    // fall through to dirName
                }
            }
        }

        // 3. Directory name (stable fallback)
        dirName
    }
}

private fun dictionaryPriorityMap(profile: AnkiProfile, context: Context): Map<String, Int> =
    profile.dictionaryOrder
        .map { getDictionaryTitle(context, it) }
        .distinct()
        .withIndex()
        .associate { it.value to it.index }

private fun dictionaryPriority(priorityMap: Map<String, Int>, dictName: String?): Int =
    dictName?.let { priorityMap[it] } ?: Int.MAX_VALUE

private fun LookupResult.withOrderedDictionaries(priorityMap: Map<String, Int>): LookupResult {
    if (priorityMap.isEmpty()) return this
    return copy(
        term = term.copy(
            glossaries = term.glossaries.sortedByDictionaryPriority(priorityMap) { it.dictName }.toTypedArray(),
            frequencies = term.frequencies.sortedByDictionaryPriority(priorityMap) { it.dictName }.toTypedArray(),
            pitches = term.pitches.sortedByDictionaryPriority(priorityMap) { it.dictName }.toTypedArray(),
        ),
    )
}

private inline fun <T> Array<T>.sortedByDictionaryPriority(
    priorityMap: Map<String, Int>,
    crossinline dictName: (T) -> String,
): List<T> {
    if (priorityMap.isEmpty() || size <= 1) return toList()
    return withIndex()
        .sortedWith(
            compareBy<IndexedValue<T>> { dictionaryPriority(priorityMap, dictName(it.value)) }
                .thenBy { it.index },
        )
        .map { it.value }
}

internal fun buildKanjiEntryJson(character: String, entry: KanjiEntry): JsonObject = buildJsonObject {
    put("matched", character)
    put("deinflected", character)
    put(
        "kanji",
        buildJsonObject {
            put("character", character)
            put("dictName", entry.dictName)
            putJsonArray("onyomi") {
                for (reading in entry.onyomi.split(",").map { it.trim() }.filter { it.isNotEmpty() }) {
                    add(JsonPrimitive(reading))
                }
            }
            putJsonArray("kunyomi") {
                for (reading in entry.kunyomi.split(",").map { it.trim() }.filter { it.isNotEmpty() }) {
                    add(JsonPrimitive(reading))
                }
            }
            put("tags", entry.tags)
            putJsonArray("definitions") {
                for (def in entry.definitions) {
                    add(JsonPrimitive(def))
                }
            }
            put(
                "stats",
                buildJsonObject {
                    for ((key, value) in entry.stats) put(key, value)
                },
            )
        },
    )
}
