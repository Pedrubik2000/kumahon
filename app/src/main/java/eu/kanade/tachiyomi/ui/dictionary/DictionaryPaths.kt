package eu.kanade.tachiyomi.ui.dictionary

import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

private var cachedDictionaryPaths: chimahon.DictionaryPaths? = null
private var lastProfileHash: Int? = null
private var lastDictDirModified: Long = 0L

/** The profile's dictionaries, with kumahon's per-series character dictionaries first (their entries show the face). */
fun getDictionaryPaths(context: android.content.Context, activeProfileOverride: chimahon.anki.AnkiProfile? = null): chimahon.DictionaryPaths {
    val paths = getProfileDictionaryPaths(context, activeProfileOverride)
    val chars = chimahon.chardict.CharacterDictionary.termFolders(context)
    return if (chars.isEmpty()) paths else paths.copy(termPaths = chars + paths.termPaths)
}

private fun getProfileDictionaryPaths(context: android.content.Context, activeProfileOverride: chimahon.anki.AnkiProfile? = null): chimahon.DictionaryPaths {
    val dictionariesDir = File(context.getExternalFilesDir(null), "dictionaries")
    if (!dictionariesDir.exists()) return chimahon.DictionaryPaths()

    val currentModified = dictionariesDir.lastModified()
    if (cachedDictionaryPaths != null && lastDictDirModified == currentModified) {
        val activeProfile = activeProfileOverride ?: run {
            try {
                Injekt.get<DictionaryPreferences>().profileStore.getActiveProfile()
            } catch (_: Exception) {
                null
            }
        }
        if (activeProfile != null && lastProfileHash == activeProfile.hashCode()) {
            return cachedDictionaryPaths!!
        }
    }

    val typeDirs = mapOf(
        "term" to File(dictionariesDir, "term"),
        "frequency" to File(dictionariesDir, "frequency"),
        "pitch" to File(dictionariesDir, "pitch"),
        "kanji" to File(dictionariesDir, "kanji"),
    )

    val allDictNames = typeDirs.values.flatMap { dir ->
        if (!dir.isDirectory) {
            emptyList()
        } else {
            dir.listFiles()?.filter { it.isDirectory }?.map { it.name }.orEmpty()
        }
    }.distinct()

    if (allDictNames.isEmpty()) return chimahon.DictionaryPaths()

    val prefs = try {
        DictionaryPreferences(Injekt.get())
    } catch (_: Exception) {
        return chimahon.DictionaryPaths(
            termPaths = allDictNames.filter { name -> File(typeDirs["term"]!!, name).isDirectory }.map { File(typeDirs["term"]!!, it).absolutePath }.sorted(),
            freqPaths = allDictNames.filter { name -> File(typeDirs["frequency"]!!, name).isDirectory }.map { File(typeDirs["frequency"]!!, it).absolutePath }.sorted(),
            pitchPaths = allDictNames.filter { name -> File(typeDirs["pitch"]!!, name).isDirectory }.map { File(typeDirs["pitch"]!!, it).absolutePath }.sorted(),
            kanjiPaths = allDictNames.filter { name -> File(typeDirs["kanji"]!!, name).isDirectory }.map { File(typeDirs["kanji"]!!, it).absolutePath }.sorted(),
        )
    }

    val activeProfile = activeProfileOverride ?: run {
        prefs.profileStore.migrateIfEmpty(
            defaultName = "Default",
            legacyValues = chimahon.anki.AnkiProfileStore.LegacyAnkiValues(
                deck = prefs.legacyAnkiDeck().get(),
                model = prefs.legacyAnkiModel().get(),
                fieldMap = prefs.legacyAnkiFieldMap().get(),
                tags = prefs.legacyAnkiDefaultTags().get(),
                dupCheck = prefs.legacyAnkiDuplicateCheck().get(),
                dupScope = prefs.legacyAnkiDuplicateScope().get(),
                dupAction = prefs.legacyAnkiDuplicateAction().get(),
                cropMode = prefs.legacyAnkiCropMode().get(),
            ),
            allDictNames = allDictNames,
        )
        prefs.profileStore.getActiveProfile()
    }

    val profileOrder = activeProfile.dictionaryOrder.filter { it in allDictNames }
    val newDicts = allDictNames.filter { it !in activeProfile.dictionaryOrder }
    val orderedNames = profileOrder + newDicts

    val enabled = activeProfile.enabledDictionaries
    val finalNames = if (enabled.isEmpty()) orderedNames else orderedNames.filter { it in enabled }

    fun pathsForType(type: String): List<String> {
        val typeDir = typeDirs[type] ?: return emptyList()
        return finalNames
            .filter { name -> File(typeDir, name).isDirectory }
            .map { name -> File(typeDir, name).absolutePath }
    }

    val result = chimahon.DictionaryPaths(
        termPaths = pathsForType("term"),
        freqPaths = pathsForType("frequency"),
        pitchPaths = pathsForType("pitch"),
        kanjiPaths = pathsForType("kanji"),
    )
    val currentProfileHash = activeProfile.hashCode()

    cachedDictionaryPaths = result
    lastProfileHash = currentProfileHash
    lastDictDirModified = currentModified
    return result
}

