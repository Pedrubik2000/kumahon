package eu.kanade.tachiyomi.ui.reader.viewer

import chimahon.ocr.OcrLineGeometry as ChimahonLineGeometry
import chimahon.ocr.OcrTextBlock as ChimahonTextBlock
import chimahon.ocr.extractOcrLookupText
import chimahon.ocr.isOcrLookupStartChar
import chimahon.ocr.orderedLineIndices

typealias OcrTextBlock = ChimahonTextBlock
typealias OcrLineGeometry = ChimahonLineGeometry

/**
 * The block (and its lines) grown [z] times around the block's centre, moved back inside the page when it fits:
 * the tapped box drawn bigger ("Tapped text size"), its lines keeping their places relative to each other.
 */
fun OcrTextBlock.zoomed(z: Float): OcrTextBlock {
    val cx = (xmin + xmax) / 2f
    val cy = (ymin + ymax) / 2f
    fun shift(lo: Float, hi: Float) = if (hi - lo >= 1f) 0f else if (lo < 0f) -lo else if (hi > 1f) 1f - hi else 0f
    val dx = shift(cx + (xmin - cx) * z, cx + (xmax - cx) * z)
    val dy = shift(cy + (ymin - cy) * z, cy + (ymax - cy) * z)
    fun x(v: Float) = cx + (v - cx) * z + dx
    fun y(v: Float) = cy + (v - cy) * z + dy
    return copy(
        xmin = x(xmin), ymin = y(ymin), xmax = x(xmax), ymax = y(ymax),
        lineGeometries = lineGeometries?.map { it.copy(xmin = x(it.xmin), ymin = y(it.ymin), xmax = x(it.xmax), ymax = y(it.ymax)) },
    )
}

/**
 * Returns the full text of the block by joining all lines.
 * Lines are concatenated without separator (correct for Japanese, no spaces between lines).
 */
val OcrTextBlock.fullText: String
    get() = lines.joinToString("")

/**
 * Returns block text in reading order derived from the line geometry.
 *
 * OCR engines can return line text in detection order, which is not always the
 * same order the OCR box is read in. Geometry lets Anki sentence export use the
 * same block ordering as the visible text box.
 */
val OcrTextBlock.orderedFullText: String
    get() = orderedLineIndices().joinToString("") { index -> lines[index] }

/**
 * Returns the full text of the block with a space separator between lines for
 * horizontal text. Used for display in the selection panel and popup sentence
 * context where words at line boundaries would otherwise be concatenated.
 * Adjacent-line word overlap from OCR boundary duplication is trimmed.
 */
val OcrTextBlock.displayText: String
    get() {
        if (vertical) return lines.joinToString("")
        val out = mutableListOf(lines.firstOrNull() ?: return "")
        for (i in 1 until lines.size) {
            out.add(trimLineOverlap(out.last(), lines[i]))
        }
        return out.joinToString(" ")
    }

/**
 * Returns display text in reading order with a space separator between lines
 * for horizontal text.
 */
val OcrTextBlock.orderedDisplayText: String
    get() {
        val indices = orderedLineIndices()
        if (vertical) return indices.joinToString("") { lines[it] }
        val ordered = indices.map { lines[it] }
        val out = mutableListOf(ordered.firstOrNull() ?: return "")
        for (i in 1 until ordered.size) {
            out.add(trimLineOverlap(out.last(), ordered[i]))
        }
        return out.joinToString(" ")
    }

fun OcrTextBlock.toOrderedOffset(rawOffset: Int): Int = shownOffset(rawOffset, orderedLineIndices())

fun OcrTextBlock.toDisplayOffset(rawOffset: Int): Int = shownOffset(rawOffset, lines.indices.toList())

private fun OcrTextBlock.shownOffset(rawOffset: Int, order: List<Int>): Int {
    if (lines.isEmpty()) return 0

    val safeRawOffset = rawOffset.coerceIn(0, fullText.length)
    var rawLineStart = 0
    var rawLineIndex = lines.lastIndex
    var offsetInLine = lines.last().length

    for (i in lines.indices) {
        val lineLength = lines[i].length
        val rawLineEnd = rawLineStart + lineLength
        if (safeRawOffset < rawLineEnd) {
            rawLineIndex = i
            offsetInLine = safeRawOffset - rawLineStart
            break
        }
        rawLineStart = rawLineEnd
    }

    var shownStart = 0
    var previous: String? = null
    for (index in order) {
        val shown = when {
            vertical -> lines[index]
            previous == null -> lines[index]
            else -> trimLineOverlap(previous, lines[index])
        }
        if (index == rawLineIndex) {
            val trimmed = lines[index].length - shown.length
            return shownStart + (offsetInLine - trimmed).coerceIn(0, shown.length)
        }
        shownStart += shown.length + if (vertical) 0 else 1
        previous = shown
    }
    return shownStart
}

internal fun isLookupStartChar(char: Char): Boolean {
    return isOcrLookupStartChar(char)
}

internal fun extractOcrLookupString(text: String, start: Int): String {
    return extractOcrLookupText(text, start)
}

internal fun uniformCharOffset(
    block: OcrTextBlock,
    localX: Float,
    localY: Float,
    screenW: Float,
    screenH: Float,
): Int {
    if (block.vertical) {
        val columns = block.lines.ifEmpty { listOf(block.fullText) }
        if (columns.isEmpty()) return 0

        val columnWidth = (screenW / columns.size.coerceAtLeast(1)).coerceAtLeast(1f)
        val maxChars = columns.maxOfOrNull { it.length }?.coerceAtLeast(1) ?: 1
        val rowHeight = (screenH / maxChars).coerceAtLeast(1f)
        val contentTop = (screenH - rowHeight * maxChars) / 2f

        val fromRight = (screenW - localX).coerceIn(0f, screenW)
        val columnIndex = (fromRight / columnWidth)
            .toInt()
            .coerceIn(0, columns.lastIndex)

        val columnText = columns[columnIndex]
        val charsInColumn = columnText.length.coerceAtLeast(1)
        val yInColumn = (localY - contentTop)
            .coerceIn(0f, (rowHeight * charsInColumn - 0.001f).coerceAtLeast(0f))
        val charIndex = (yInColumn / rowHeight)
            .toInt()
            .coerceIn(0, charsInColumn - 1)

        return columns.take(columnIndex).sumOf { it.length } + charIndex
    }

    val lineCount = block.lines.size.coerceAtLeast(1)
    val lineIndex = (localY / (screenH / lineCount))
        .toInt().coerceIn(0, lineCount - 1)
    val line = block.lines[lineIndex]
    val charIndex = (localX / (screenW / line.length.coerceAtLeast(1)))
        .toInt().coerceIn(0, line.length - 1)
    return block.lines.take(lineIndex).sumOf { it.length } + charIndex
}

/**
 * Trims any leading text from [curr] that duplicates the trailing text of
 * [prev] at an OCR line boundary. Only triggers for ≥4-char matches that
 * are whole-word on both sides, avoiding false positives on short /
 * non-whitespace-delimited text (CJK).
 */
private fun trimLineOverlap(prev: String, curr: String): String {
    val a = prev.trimEnd()
    val b = curr.trimStart()
    if (a.length < 4 || b.length < 4) return curr.trimStart()
    val maxLen = minOf(a.length, b.length)
    for (len in maxLen downTo 4) {
        if (a.takeLast(len) != b.take(len)) continue
        val beforeWord = len == a.length || a[a.length - len - 1].isWhitespace()
        val afterWord = len == b.length || b[len].isWhitespace()
        if (beforeWord && afterWord) {
            return b.substring(len).trimStart()
        }
    }
    return curr.trimStart()
}
