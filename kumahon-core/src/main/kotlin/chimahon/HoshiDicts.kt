package chimahon

data class ImportResult(
    val success: Boolean,
    val title: String,
    val termCount: Long,
    val metaCount: Long,
    val freqCount: Long,
    val pitchCount: Long,
    val kanjiCount: Long,
    val mediaCount: Long,
)

data class KanjiEntry(
    val dictName: String,
    val onyomi: String,
    val kunyomi: String,
    val tags: String,
    val definitions: Array<String>,
    val stats: Map<String, String>,
)

data class KanjiResult(
    val character: String,
    val entries: Array<KanjiEntry>,
)

object HoshiNativeLoader {
    @Volatile
    var load: () -> Unit = { System.loadLibrary("hoshidicts_jni") }
}

object HoshiDicts {
    init {
        HoshiNativeLoader.load()
    }

    external fun importDictionary(zipPath: String, outputDir: String): ImportResult
    external fun probeEntryTypes(dictPath: String): LongArray
    external fun createLookupObject(): Long
    external fun destroyLookupObject(session: Long)
    external fun rebuildQuery(
        session: Long,
        termPaths: Array<String>,
        freqPaths: Array<String>,
        pitchPaths: Array<String>,
        kanjiPaths: Array<String>,
    )

    external fun lookup(session: Long, text: String, maxResults: Int, scanLength: Int): Array<LookupResult>
    external fun query(session: Long, text: String): Array<TermResult>
    external fun queryKanji(session: Long, character: String): KanjiResult
    external fun getStyles(session: Long): Array<DictionaryStyle>
    external fun getMediaFile(session: Long, dictName: String, mediaPath: String): ByteArray?

    fun query(session: Long, texts: List<String>, maxResults: Int): List<TermResult> {
        return texts.flatMap { query(session, it).toList() }
            .distinctBy { it.expression to it.reading }
            .take(maxResults)
    }
}
