package chimahon

data class TransformGroup(
    val name: String,
    val description: String,
)

data class DictionaryStyle(
    val dictName: String,
    val styles: String,
)

data class Frequency(
    val value: Int,
    val displayValue: String,
)

data class GlossaryEntry(
    val dictName: String,
    val glossary: String,
    val definitionTags: String,
    val termTags: String,
)

data class FrequencyEntry(
    val dictName: String,
    val frequencies: Array<Frequency>,
)

data class PitchEntry(
    val dictName: String,
    val pitchPositions: IntArray,
)

data class Cloze(
    val sentence: String,
    val prefix: String,
    val body: String,
    val bodyKana: String,
    val suffix: String,
)

data class MediaInfo(
    val mangaTitle: String,
    val chapterName: String,
)

data class TermResult(
    val expression: String,
    val reading: String,
    val rules: String,
    val glossaries: Array<GlossaryEntry>,
    val frequencies: Array<FrequencyEntry>,
    val pitches: Array<PitchEntry>,
)

data class LookupResult(
    val matched: String,
    val deinflected: String,
    val process: Array<TransformGroup>,
    val term: TermResult,
    val preprocessorSteps: Int,
)

data class LookupResult2(
    val results: List<LookupResult>,
    val styles: List<DictionaryStyle>,
    val mediaDataUris: Map<String, String>,
    val error: String?,
)
