package eu.kanade.tachiyomi.ui.glass.popup

/** The pure parts of the word card A standard: folded alternatives under the quick card, and which taps open no card. */
object WordCardLogic {

    // ── folded alternatives (E2) ─────────────────────────────────────────

    enum class Kind(val title: String) { READINGS("OTHER READINGS"), SHORTER("SHORTER"), WORDS("OTHER WORDS") }

    /** What the grouping needs of a lookup result. */
    class Cand(val expression: String, val reading: String, val matched: String)

    class Group(val kind: Kind, val indices: List<Int>)

    /**
     * The results other than [shown] under their headers, in this order: OTHER READINGS (the first result's expression with another
     * reading), SHORTER (an expression shorter than the first result's matched text), OTHER WORDS (the rest). Empty groups are left out.
     */
    fun groups(all: List<Cand>, shown: Int): List<Group> {
        val first = all.firstOrNull() ?: return emptyList()
        // the same word with the same reading is another entry of it (a dictionary's sub-entry, 給食センター under 給食), not an alternative
        val by = all.indices.filter { it != shown && (it == 0 || !subEntry(all[it], first)) }.groupBy {
            val c = all[it]
            when {
                c.expression == first.expression -> Kind.READINGS
                c.expression.length < first.matched.length -> Kind.SHORTER
                else -> Kind.WORDS
            }
        }
        // SHORTER and OTHER WORDS: one row per word (給 comes with a dozen readings; the full popup has them all)
        return Kind.entries.mapNotNull { k -> by[k]?.let { rows -> Group(k, if (k == Kind.READINGS) rows else rows.distinctBy { all[it].expression }) } }
    }

    /**
     * The same word whose reading is the same, empty, the first one's plus more (給食 / きゅうしょくセンター) or in katakana (an old
     * spelling a dictionary gives a kanji word: 給食 / キフショク): a sub-entry, not another reading.
     */
    private fun subEntry(c: Cand, first: Cand) = c.expression == first.expression &&
        (c.reading.isEmpty() || c.reading.startsWith(first.reading) || c.reading.any { it in 'ァ'..'ヺ' })

    /** With 4 or more rows only the first 2 show (in header order) until expanded; the second is how many are hidden. */
    fun fold(groups: List<Group>, expanded: Boolean): Pair<List<Group>, Int> {
        val total = groups.sumOf { it.indices.size }
        if (expanded || total < 4) return groups to 0
        var left = 2
        val shown = groups.mapNotNull { g -> g.indices.take(left).also { left -= it.size }.takeIf { it.isNotEmpty() }?.let { Group(g.kind, it) } }
        return shown to total - 2
    }

    // ── particles (E10), the port of kumapie's rule ──────────────────────

    private const val PARTICLES = "はがをにのへでともやかて"
    private val number = Regex("第?(?:[0-9０-９]++[\\p{script=Han}ヶかつ]{0,3}+)++")

    private fun isKana(c: Char) = c in 'ぁ'..'ゖ' || c in 'ァ'..'ヺ' || c == 'ー' || c in 'ｦ'..'ﾟ'
    private fun isKanji(c: Char) = Character.UnicodeScript.of(c.code) == Character.UnicodeScript.HAN

    private fun isNoise(s: String): Boolean {
        if (s.isEmpty() || s.any { Character.getType(it) == Character.FORMAT.toInt() }) return true
        if (s.none { isKana(it) || isKanji(it) }) return true
        if (s.length == 1 && isKana(s[0]) && s[0] !in PARTICLES) return true
        return s == "々" || number.matches(s)
    }

    /** False for noise and for a lone particle (は が を に の へ で と も や か て, or って): nothing to look up there. */
    fun opensCard(surface: String): Boolean {
        val t = surface.trim()
        return !isNoise(t) && !(t.length == 1 && t[0] in PARTICLES) && t != "って"
    }
}
