package chimahon.ocr

private const val MAX_DIFFERENT_CHARS = 2

private fun comparable(mine: String, lens: String): Boolean =
    mine.length == lens.length && mine.indices.count { mine[it] != lens[it] } in 1..MAX_DIFFERENT_CHARS

fun OcrTextBlock.lensAlternative(): OcrTextBlock? {
    val lens = lensLines?.takeIf { it.size == lines.size } ?: return null
    val out = lines.mapIndexed { i, line -> if (comparable(line, lens[i])) lens[i] else line }
    return if (out == lines) null else copy(lines = out)
}

fun OcrTextBlock.lensLookupText(start: Int, order: List<Int> = lines.indices.toList()): String? {
    val alternative = lensAlternative() ?: return null
    val mine = extractOcrLookupText(order.joinToString("") { lines[it] }, start)
    return extractOcrLookupText(order.joinToString("") { alternative.lines[it] }, start).takeIf { it != mine }
}

fun OcrTextBlock.withLensWord(start: Int, count: Int, order: List<Int> = lines.indices.toList()): OcrTextBlock {
    val alternative = lensAlternative() ?: return this
    val out = lines.toMutableList()
    var lineStart = 0
    for (i in order) {
        val line = lines[i]
        val from = (start - lineStart).coerceAtLeast(0)
        val to = (start + count - lineStart).coerceAtMost(line.length)
        if (from < to) out[i] = line.replaceRange(from, to, alternative.lines[i].substring(from, to))
        lineStart += line.length
    }
    return copy(lines = out)
}

fun lensWordWins(hayaiMatch: Int?, lensMatch: Int?): Boolean = (lensMatch ?: 0) > (hayaiMatch ?: 0)
