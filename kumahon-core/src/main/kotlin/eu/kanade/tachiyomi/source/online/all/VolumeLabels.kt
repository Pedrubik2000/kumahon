package eu.kanade.tachiyomi.source.online.all

object VolumeLabels {
    private const val MAX_SPAN = 200

    const val ITEM = """\d+[a-z]?(?:\s*-\s*\d+[a-z]?)?"""
    const val SEP = """\s*[、,，+＋&＆・]\s*"""
    const val LIST = """$ITEM(?:$SEP$ITEM)+"""

    private val noise = Regex(
        """\([^)]*\)|（[^）]*）|【[^】]*】|\.(?:rar|zip|7z|cbz|cbr|cb7|pdf|epub)(?:\.html)?\b|[\d.]+\s*[KMGT]i?B\b""",
        RegexOption.IGNORE_CASE,
    )
    private const val DASH = """\s*[-~～〜]\s*"""
    private val complete = Regex("""全\s*(\d{1,3})\s*巻""")
    private val listItem = Regex("""(\d{1,3})[a-z]?(?:$DASH(\d{1,3})[a-z]?)?""", RegexOption.IGNORE_CASE)
    private val japaneseList = Regex("""(?<!\d)($LIST)\s*巻""", RegexOption.IGNORE_CASE)
    private val listSep = Regex(SEP)
    private val japanese = Regex("""(?<!\d)(\d{1,3})(?:$DASH(\d{1,3}))?\s*巻""")
    private val marked = Regex(
        """(?<![a-z])(?:v|vol\.?|volume)\s*(\d{1,3})(?:$DASH(?:v|vol\.?)?\s*(\d{1,3}))?(?!\d)""",
        RegexOption.IGNORE_CASE,
    )

    private val bare = Regex(
        """^(\d{1,3})(?:[a-z]{1,2}\d?)?(?:-(\d{1,3}))?(?:[a-z]{1,2}\d?)?\+?$""",
        RegexOption.IGNORE_CASE,
    )
    private val separators = Regex("""[\s　_,]+""")

    private val scanMark = Regex("""(?<![a-z\d])(?:v|vol\.?)?\d{1,3}(?:-\d{1,3})?s(?![a-z])""", RegexOption.IGNORE_CASE)

    private val chapterWord = Regex("""(?<![a-z])(?:chapter|chap\.?|ch\.?)[\s_.-]*\d|第\s*\d+\s*話|\d\s*話""", RegexOption.IGNORE_CASE)
    private val pageFile = Regex("""\.(?:jpe?g|png|webp|avif|gif|bmp)$""", RegexOption.IGNORE_CASE)

    fun areChapters(paths: List<String>): Boolean {
        val units = paths.map { p ->
            val parts = p.trim('/').split('/')
            if (pageFile.containsMatchIn(parts.last())) parts.getOrNull(parts.size - 2).orEmpty() else parts.last()
        }.filter { it.isNotEmpty() }.distinct()
        return units.isNotEmpty() && units.count { chapterWord.containsMatchIn(halfWidthDigits(it)) } * 2 >= units.size
    }

    fun scans(label: String): Boolean = scanMark.containsMatchIn(noise.replace(halfWidthDigits(label), " "))

    fun volumes(label: String): Set<Int> {
        val s = noise.replace(halfWidthDigits(label), " ")
        complete.find(s)?.let { return span(1, it.groupValues[1]) }
        val listed = japaneseList.findAll(s).flatMap { m -> listItem.findAll(m.groupValues[1]).flatMap { range(it) } }.toSet()
        if (listed.isNotEmpty()) return listed
        val jp = japanese.findAll(s).flatMap { range(it) }.toSet()
        if (jp.isNotEmpty()) return jp
        val vol = marked.findAll(s).flatMap { range(it) }.toSet()
        if (vol.isNotEmpty()) return vol
        return s.split(separators).flatMap { token ->
            val parts = token.split(listSep).filter { it.isNotEmpty() }.map { bare.matchEntire(it) }
            if (parts.isEmpty() || parts.any { it == null }) emptyList() else parts.flatMap { range(it!!) }
        }.toSet()
    }

    private fun range(m: MatchResult): Set<Int> {
        val start = m.groupValues[1].toInt()
        val end = m.groupValues[2].ifEmpty { null } ?: return setOf(start)
        return span(start, end)
    }

    private fun span(start: Int, endText: String): Set<Int> {
        val end = endText.toInt()
        if (start == end) return setOf(start)
        if (start > end || end - start > MAX_SPAN) return emptySet()
        return (start..end).toSet()
    }

    private val stemEnd = Regex("""(?:(?<![a-z])(?:v|vol\.?|volume)\s*|[第全]\s*)?\d""", RegexOption.IGNORE_CASE)
    private val word = Regex("""[\p{L}\p{N}]+""")
    private val cjk = Regex("""[\p{IsHan}\p{IsHiragana}\p{IsKatakana}]""")

    private fun stem(label: String): String = noise.replace(halfWidthDigits(label), " ").let { s ->
        s.substring(0, stemEnd.find(s)?.range?.first ?: s.length)
    }.lowercase()

    private fun key(stem: String) = word.findAll(stem).joinToString("") { it.value }

    private fun sameSeries(a: String, b: String): Boolean {
        val wa = word.findAll(a).map { it.value }.toSet()
        val ka = key(a)
        val kb = key(b)
        return cjk.containsMatchIn(a) != cjk.containsMatchIn(b) || word.findAll(b).any { it.value in wa } ||
            ka.contains(kb) || kb.contains(ka)
    }

    fun <T> dropStrays(items: List<T>, isTitle: (String) -> Boolean = { false }, label: (T) -> String): List<T> {
        val stems = items.map { stem(label(it)) }
        val named = stems.filter { key(it).isNotEmpty() }
        val top = named.groupingBy { key(it) }.eachCount().maxByOrNull { it.value } ?: return items
        if (top.value < 2 || top.value * 2 <= named.size) return items
        val main = named.first { key(it) == top.key }
        val last = items.filterIndexed { i, _ -> key(stems[i]) == top.key }.flatMap { volumes(label(it)) }.maxOrNull() ?: return items
        val first = items.indices.groupBy { key(stems[it]) }
            .mapValues { (_, ix) -> ix.flatMap { volumes(label(items[it])) }.minOrNull() }
        return items.filterIndexed { i, _ ->
            val k = key(stems[i])
            k.isEmpty() || sameSeries(stems[i], main) || isTitle(stems[i]) || (first[k] ?: 0) <= last + 2
        }
    }

    private fun halfWidthDigits(s: String) =
        String(CharArray(s.length) { i -> s[i].let { if (it in '０'..'９') '0' + (it - '０') else it } })
}
