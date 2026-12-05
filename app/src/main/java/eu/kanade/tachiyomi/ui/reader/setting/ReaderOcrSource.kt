package eu.kanade.tachiyomi.ui.reader.setting

import eu.kanade.tachiyomi.data.ocr.OcrEngineType

enum class ReaderOcrSource(
    val usesPersistentCache: Boolean,
    val recognitionEngine: OcrEngineType?,
) {
    AUTOMATIC(
        usesPersistentCache = true,
        recognitionEngine = null,
    ),
    GOOGLE_LENS(
        usesPersistentCache = false,
        recognitionEngine = OcrEngineType.CLOUD,
    ),
    LOCAL(
        usesPersistentCache = false,
        recognitionEngine = OcrEngineType.LOCAL,
    ),
    ;

    companion object {
        fun availableSources(localOcrAvailable: Boolean): List<ReaderOcrSource> {
            return entries.filter { source ->
                when (source) {
                    LOCAL -> localOcrAvailable
                    else -> true
                }
            }
        }
    }
}
