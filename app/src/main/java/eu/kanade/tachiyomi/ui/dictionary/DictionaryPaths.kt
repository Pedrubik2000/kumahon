package eu.kanade.tachiyomi.ui.dictionary

fun getDictionaryPaths(context: android.content.Context, activeProfileOverride: chimahon.anki.AnkiProfile? = null): chimahon.DictionaryPaths {
    return chimahon.DictionaryPaths(termPaths = eu.kanade.tachiyomi.data.dictionary.OwnedChars.chooseChars(context, chimahon.chardict.CharacterDictionary.termFolders(context, chimahon.ocr.KumapieColours.work), chimahon.ocr.KumapieColours.work))
}
