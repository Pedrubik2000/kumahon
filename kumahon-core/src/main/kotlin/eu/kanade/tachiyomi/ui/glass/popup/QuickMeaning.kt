package eu.kanade.tachiyomi.ui.glass.popup

import kumahub.glossary.GlossaryNodes

/** What the quick lookup card shows of a word's glossaries: the first dictionary's label and at most [MAX_LINES] meaning lines. */
object QuickMeaning {
    const val MAX_LINES = 3

    /** [dictionary] first dictionary with meaning text, [tags] its part of speech (the glossary's own tag pills), [lines] up to 3, [hidden] meaning lines cut + other dictionaries. */
    class Card(val dictionary: String, val tags: List<String>, val lines: List<String>, val others: List<String>, val hidden: Int, val index: Int = 0)

    /** [entries] = (dictionary name, raw glossary, definition tags) in the user's dictionary order; null = no entry has a meaning line. */
    fun of(entries: List<Triple<String, String, String>>): Card? {
        val budget = { GlossaryNodes.Budget(chars = 4_000, blocks = 60) }
        for ((i, e) in entries.withIndex()) {
            val blocks = GlossaryNodes.build(e.second, budget())
            val lines = GlossaryNodes.meaningLines(blocks).let { all -> all.filterNot(::labelOnly).ifEmpty { all } }
            if (lines.isEmpty()) continue
            val pills = blocks.flatMap { b -> b.runs.filter { it.pill }.map { it.text.trim() } }.filter { it.isNotEmpty() }
            val tags = pills.ifEmpty { e.third.split(' ').filter { it.isNotBlank() } }.distinct().take(2)
            val others = entries.filterIndexed { j, o -> j != i && o.first != e.first }.map { it.first }.distinct()
            return Card(e.first, tags, lines.take(MAX_LINES), others, (lines.size - MAX_LINES).coerceAtLeast(0) + others.size, i)
        }
        return null
    }

    private val BRACKETED = Regex("""[（(【\[][^）)】\]]*[）)】\]]""")

    /** A line that only names the word type, e.g. "（名 sust.）スル" of a monolingual dictionary: no meaning to show. */
    fun labelOnly(line: String): Boolean = line.replace(BRACKETED, "").trim().length <= 3

    /** The pattern in kanji, as the mockup shows it (中高). */
    fun patternKanji(n: Int, moraCount: Int): String = when (kumahub.glossary.Reading.patternName(n, moraCount)) {
        "heiban" -> "平板"
        "atamadaka" -> "頭高"
        "odaka" -> "尾高"
        else -> "中高"
    }
}
