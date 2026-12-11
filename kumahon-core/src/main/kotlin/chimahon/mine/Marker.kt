package chimahon.mine

object Marker {
    const val EXPRESSION = "expression"
    const val READING = "reading"
    const val FURIGANA = "furigana"
    const val FURIGANA_PLAIN = "furigana-plain"
    const val AUDIO = "audio"
    const val GLOSSARY = "glossary"
    const val GLOSSARY_BRIEF = "glossary-brief"
    const val GLOSSARY_PLAIN = "glossary-plain"
    const val GLOSSARY_PLAIN_NO_DICT = "glossary-plain-no-dictionary"
    const val GLOSSARY_NO_DICT = "glossary-no-dictionary"
    const val GLOSSARY_FIRST = "glossary-first"
    const val GLOSSARY_FIRST_NO_DICT = "glossary-first-no-dictionary"
    const val GLOSSARY_FIRST_BRIEF = "glossary-first-brief"
    const val SENTENCE = "sentence"
    const val SENTENCE_BOLD = "sentence-bold"
    const val CLOZE_PREFIX = "cloze-prefix"
    const val CLOZE_BODY = "cloze-body"
    const val CLOZE_BODY_KANA = "cloze-body-kana"
    const val CLOZE_SUFFIX = "cloze-suffix"
    const val TAGS = "tags"
    const val PART_OF_SPEECH = "part-of-speech"
    const val CONJUGATION = "conjugation"
    const val DICTIONARY = "dictionary"
    const val DICTIONARY_ALIAS = "dictionary-alias"
    const val FREQUENCIES = "frequencies"
    const val FREQUENCY_LOWEST = "frequency-lowest"
    const val FREQUENCY_HARMONIC_RANK = "frequency-harmonic-rank"
    const val FREQUENCY_AVERAGE_RANK = "frequency-average-rank"
    const val PITCH_ACCENTS = "pitch-accents"
    const val PITCH_ACCENT_POSITIONS = "pitch-accent-positions"
    const val PITCH_ACCENT_CATEGORIES = "pitch-accent-categories"
    const val SCREENSHOT = "screenshot"
    const val SEARCH_QUERY = "search-query"
    const val URL = "url"
    const val CHAPTER = "chapter"
    const val MEDIA = "media"
    const val SINGLE_GLOSSARY = "single-glossary"
    const val MORAE = "morae"
    const val PITCH_ACCENT_GRAPHS = "pitch-accent-graphs"
    const val PITCH_ACCENT_GRAPHS_JJ = "pitch-accent-graphs-jj"
    const val PITCH_ACCENT_COMPOSITE = "pitch-accent-composite"
    const val SENTENCE_FURIGANA = "sentence-furigana"
    const val SENTENCE_FURIGANA_PLAIN = "sentence-furigana-plain"
    const val SENTENCE_TRANSLATION = "sentence-translation"
    const val POPUP_SELECTION_TEXT = "popup-selection-text"
    const val SELECTED_GLOSSARY = "selected-glossary"
    const val MEDIA_NAME = "media-name"
    const val WORD_AUDIO = "word-audio"
    const val SENTENCE_AUDIO = "sentence-audio"

    val ALL: List<String> = listOf(
        EXPRESSION, READING, GLOSSARY, SENTENCE, SCREENSHOT, WORD_AUDIO, AUDIO,
        SELECTED_GLOSSARY, SINGLE_GLOSSARY,

        FURIGANA, FURIGANA_PLAIN,

        GLOSSARY_BRIEF, GLOSSARY_PLAIN, GLOSSARY_PLAIN_NO_DICT, GLOSSARY_NO_DICT,
        GLOSSARY_FIRST, GLOSSARY_FIRST_NO_DICT, GLOSSARY_FIRST_BRIEF,

        SENTENCE_BOLD, CLOZE_PREFIX, CLOZE_BODY, CLOZE_BODY_KANA, CLOZE_SUFFIX,
        SENTENCE_FURIGANA, SENTENCE_FURIGANA_PLAIN,

        PITCH_ACCENTS, PITCH_ACCENT_POSITIONS, PITCH_ACCENT_CATEGORIES,
        PITCH_ACCENT_GRAPHS, PITCH_ACCENT_GRAPHS_JJ, PITCH_ACCENT_COMPOSITE, MORAE,

        FREQUENCIES, FREQUENCY_LOWEST, FREQUENCY_HARMONIC_RANK, FREQUENCY_AVERAGE_RANK,

        TAGS, PART_OF_SPEECH, CONJUGATION, DICTIONARY, DICTIONARY_ALIAS,

        URL, CHAPTER, MEDIA, MEDIA_NAME,

        SENTENCE_AUDIO, POPUP_SELECTION_TEXT,
    )

    val ALL_WITH_TODO: List<String> = ALL

    val TODO_MARKERS = setOf<String>()

    val AUTO_DETECT_ALIASES: Map<String, List<String>> = mapOf(
        EXPRESSION to listOf("expression", "phrase", "term", "word"),
        READING to listOf("reading", "expression-reading", "term-reading", "word-reading"),
        FURIGANA to listOf("furigana", "expression-furigana", "term-furigana", "word-furigana"),
        GLOSSARY to listOf("glossary", "definition", "meaning"),
        WORD_AUDIO to listOf("audio", "sound", "word-audio", "term-audio", "expression-audio", "wordaudio"),
        DICTIONARY to listOf("dictionary", "dict"),
        PITCH_ACCENTS to listOf("pitch-accents", "pitch", "pitch-accent", "pitchaccent", "pitchaccents", "accent", "pitch-pattern"),
        PITCH_ACCENT_POSITIONS to listOf("pitch-accent-positions", "pitch-position", "pitch-positions", "pitchpositions", "positions", "pitchaccentpositions"),
        PITCH_ACCENT_CATEGORIES to listOf("pitch-accent-categories", "pitch-categories", "pitchcategories", "categories", "pitchaccentcategories"),
        PITCH_ACCENT_GRAPHS to listOf("pitch-accent-graphs", "pitch-graphs", "graphs", "pitchaccentgraphs"),
        SENTENCE to listOf("sentence", "example-sentence"),
        SENTENCE_FURIGANA to listOf("sentence-furigana", "sentencefurigana", "sentence_furigana"),
        SENTENCE_FURIGANA_PLAIN to listOf("sentence-furigana-plain", "sentencefuriganaplain", "sentence_furigana_plain"),
        CLOZE_BODY to listOf("cloze-body", "cloze"),
        CLOZE_PREFIX to listOf("cloze-prefix"),
        CLOZE_SUFFIX to listOf("cloze-suffix"),
        FREQUENCIES to listOf("frequencies", "frequency-list"),
        FREQUENCY_HARMONIC_RANK to listOf("frequency-harmonic-rank", "freq", "frequency", "freq-rank", "frequency-rank", "freq-sort", "freqency-sort", "freqsort"),
        FREQUENCY_AVERAGE_RANK to listOf("freq-avg", "frequency-average"),
        SENTENCE_TRANSLATION to listOf("sentence-translation", "sentencetranslation", "meaning-eng"),
        POPUP_SELECTION_TEXT to listOf("selection", "selection-text", "selectiontext", "popupselectiontext", "popup-selection-text"),
        MEDIA_NAME to listOf("media-name", "medianame", "book", "manga", "series", "title", "miscinfo", "document-title", "documenttitle"),
        SEARCH_QUERY to listOf("search-query", "query"),
        SCREENSHOT to listOf("screenshot"),
        TAGS to listOf("tags", "tag"),
        PART_OF_SPEECH to listOf("part-of-speech", "pos", "part"),
        CONJUGATION to listOf("conjugation", "inflection"),
        CHAPTER to listOf("chapter", "episode"),
        MEDIA to listOf("media", "source", "context"),
        SENTENCE_AUDIO to listOf("sentence-audio", "sentenceaudio", "sentence-sound", "sentence_sound"),
    )

    fun autoDetect(fieldName: String, fieldIndex: Int, entryType: String = "term"): String? {
        if (fieldIndex == 0) {
            return if (entryType == "kanji") "character" else EXPRESSION
        }
        val lower = fieldName.trim().lowercase()
        val normalized = normalizeAutoDetectName(fieldName)
        for ((marker, aliases) in AUTO_DETECT_ALIASES) {
            if (aliases.any { alias -> lower == alias || normalized == normalizeAutoDetectName(alias) }) return marker
        }
        return null
    }

    private fun normalizeAutoDetectName(name: String): String =
        name.trim()
            .lowercase()
            .replace(Regex("""[\s_\-]+"""), "")
}
