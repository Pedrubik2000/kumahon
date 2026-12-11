package kumahon.desktop

object ChapterNumber {
    private const val NUMBER_PATTERN = """([0-9]+)(\.[0-9]+)?(\.?[a-z]+)?"""
    private val basic = Regex("""(?<=ch\.) *$NUMBER_PATTERN""")
    private val number = Regex(NUMBER_PATTERN)
    private val unwanted = Regex("""\b(?:v|ver|vol|version|volume|season|s)[^a-z]?[0-9]+""")
    private val unwantedWhiteSpace = Regex("""\s(?=extra|special|omake)""")

    fun parse(mangaTitle: String, chapterName: String): Double {
        val clean = chapterName.lowercase()
            .replace(mangaTitle.lowercase(), "").trim()
            .replace(',', '.')
            .replace('-', '.')
            .replace(unwantedWhiteSpace, "")
        val all = number.findAll(clean)
        if (all.none()) return -1.0
        if (all.count() > 1) {
            unwanted.replace(clean, "").let { name ->
                basic.find(name)?.let { return value(it) }
                number.find(name)?.let { return value(it) }
            }
        }
        return value(all.first())
    }

    private fun value(m: MatchResult): Double {
        val decimal = m.groups[2]?.value
        val alpha = m.groups[3]?.value
        return m.groups[1]!!.value.toDouble() + when {
            !decimal.isNullOrEmpty() -> decimal.toDouble()
            alpha.isNullOrEmpty() -> 0.0
            alpha.contains("extra") -> 0.99
            alpha.contains("omake") -> 0.98
            alpha.contains("special") -> 0.97
            alpha.trimStart('.').length == 1 -> (alpha.trimStart('.')[0].code - 'a'.code + 1).let { if (it >= 10) 0.0 else it / 10.0 }
            else -> 0.0
        }
    }
}
