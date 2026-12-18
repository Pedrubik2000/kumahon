package kumahon.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import chimahon.ocr.OcrCharacterLine
import chimahon.ocr.OcrHitTester
import chimahon.ocr.OcrNormalizedBounds
import chimahon.ocr.OcrTextBlock
import chimahon.ocr.extractOcrLookupText
import chimahon.ocr.lensLookupText
import chimahon.ocr.lensWordWins
import chimahon.ocr.withLensWord
import chimahon.ocr.orderedLineIndices
import kotlin.math.min

class OcrHit(val block: OcrTextBlock, val sentence: String, val offset: Int, val text: String, val line: Rect, val vertical: Boolean, val lineLength: Int, val lineOffset: Int, val page: Int = 0) {
    val key get() = "$page:${block.xmin}:${block.ymin}:$offset"

    fun span(chars: Int): Rect {
        val n = chars.coerceIn(1, (lineLength - lineOffset).coerceAtLeast(1))
        return if (vertical) {
            val ch = line.height / lineLength
            Rect(line.left, line.top + lineOffset * ch, line.right, line.top + (lineOffset + n) * ch)
        } else {
            val cw = line.width / lineLength
            Rect(line.left + lineOffset * cw, line.top, line.left + (lineOffset + n) * cw, line.bottom)
        }
    }
}

fun OcrHit.withLensWord(matchLength: (String) -> Int?): OcrHit {
    val order = block.orderedLineIndices()
    val lens = block.lensLookupText(offset, order) ?: return this
    val count = matchLength(lens) ?: return this
    if (!lensWordWins(matchLength(text), count)) return this
    val better = block.withLensWord(offset, count, order)
    val sentence = order.joinToString("") { better.lines[it] }
    return OcrHit(better, sentence, offset, extractOcrLookupText(sentence, offset), line, vertical, lineLength, lineOffset, page)
}

fun pageRects(box: Size, images: List<Size?>): List<Rect?> {
    fun fit(s: Size, w: Float, left: Float, rightAligned: Boolean): Rect {
        val k = min(w / s.width, box.height / s.height)
        val rw = s.width * k
        val rh = s.height * k
        val x = if (rightAligned) left + w - rw else left
        return Rect(x, (box.height - rh) / 2f, x + rw, (box.height + rh) / 2f)
    }
    return when (images.size) {
        1 -> listOf(images[0]?.let { fit(it, box.width, 0f, false).let { r -> r.translate((box.width - r.width) / 2f, 0f) } })
        2 -> listOf(images[0]?.let { fit(it, box.width / 2f, 0f, true) }, images[1]?.let { fit(it, box.width / 2f, box.width / 2f, false) })
        else -> images.map { null }
    }
}

fun hitOcr(blocks: List<OcrTextBlock>, rect: Rect, at: Offset, page: Int = 0): OcrHit? {
    val nx = (at.x - rect.left) / rect.width
    val ny = (at.y - rect.top) / rect.height
    val block = OcrHitTester.findBlock(blocks, nx, ny) { OcrNormalizedBounds(it.xmin, it.ymin, it.xmax, it.ymax) } ?: return null
    val order = block.orderedLineIndices()
    val geos = block.lineGeometries?.takeIf { it.size == block.lines.size }
    val text = order.joinToString("") { block.lines[it] }
    var start = 0
    val lines = order.mapNotNull { i ->
        val t = block.lines[i]
        val g = geos?.get(i)
        val l = OcrCharacterLine(
            value = i, text = t, textOffset = start,
            left = rect.left + (g?.xmin ?: block.xmin) * rect.width, top = rect.top + (g?.ymin ?: block.ymin) * rect.height,
            right = rect.left + (g?.xmax ?: block.xmax) * rect.width, bottom = rect.top + (g?.ymax ?: block.ymax) * rect.height,
            rotation = g?.rotation ?: 0f,
            vertical = if (g != null) OcrHitTester.isLineVertical(block.vertical, g.xmin, g.ymin, g.xmax, g.ymax) else block.vertical,
        )
        start += t.length
        l.takeIf { t.isNotEmpty() }
    }
    val hit = OcrHitTester.hitLines(lines, at.x, at.y, snapDistance = Float.POSITIVE_INFINITY) ?: return null
    val line = lines.first { it.value == hit.value }
    val lookup = extractOcrLookupText(text, hit.textOffset)
    if (lookup.isEmpty()) return null
    return OcrHit(block, text, hit.textOffset, lookup, Rect(line.left, line.top, line.right, line.bottom), line.vertical, line.text.length, hit.lineOffset, page)
}

fun placePopup(anchor: Rect, popup: Size, box: Size, gap: Float = 10f): Offset {
    fun clampX(x: Float) = x.coerceIn(0f, (box.width - popup.width).coerceAtLeast(0f))
    fun clampY(y: Float) = y.coerceIn(0f, (box.height - popup.height).coerceAtLeast(0f))
    val x = clampX(if (anchor.left + popup.width > box.width) anchor.right - popup.width else anchor.left)
    val y = clampY(if (anchor.top + popup.height > box.height) anchor.bottom - popup.height else anchor.top)
    val below = anchor.bottom + gap
    val above = anchor.top - gap - popup.height
    val right = anchor.right + gap
    val left = anchor.left - gap - popup.width
    return when {
        below + popup.height <= box.height -> Offset(x, below)
        above >= 0f -> Offset(x, above)
        right + popup.width <= box.width -> Offset(right, y)
        left >= 0f -> Offset(left, y)
        else -> Offset(x, clampY(below))
    }
}
