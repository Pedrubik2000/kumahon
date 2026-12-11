package eu.kanade.tachiyomi.ui.dictionary

fun getDictionaryPaths(context: android.content.Context, activeProfileOverride: chimahon.anki.AnkiProfile? = null): chimahon.DictionaryPaths {
    return chimahon.DictionaryPaths(termPaths = chimahon.chardict.CharacterDictionary.termFolders(context, chimahon.ocr.KumapieColours.work))
}
