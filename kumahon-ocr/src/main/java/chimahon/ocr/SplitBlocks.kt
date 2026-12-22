package chimahon.ocr

private const val SPLIT_GAP = 1.5f
private const val SIDE_GAP = 1f

private fun OcrLineGeometry.from(vertical: Boolean) = if (vertical) xmin else ymin

private fun OcrLineGeometry.to(vertical: Boolean) = if (vertical) xmax else ymax

private fun OcrLineGeometry.size(vertical: Boolean) = to(vertical) - from(vertical)

private fun OcrLineGeometry.start(vertical: Boolean) = if (vertical) ymin else xmin

private fun OcrLineGeometry.end(vertical: Boolean) = if (vertical) ymax else xmax

private fun OcrTextBlock.geometries() = lineGeometries?.takeIf { it.size == lines.size && it.size >= 2 }

private fun OcrTextBlock.sideBySide(lines: List<Int>): List<List<Int>> {
    val geometries = geometries() ?: return listOf(lines)
    val thickness = lines.map { geometries[it].size(vertical) }.sorted()[lines.size / 2]
    val sorted = lines.sortedBy { geometries[it].start(vertical) }
    val groups = mutableListOf(mutableListOf(sorted.first()))
    var end = geometries[sorted.first()].end(vertical)
    for (i in sorted.drop(1)) {
        val g = geometries[i]
        if (g.start(vertical) - end >= thickness * SIDE_GAP) groups += mutableListOf(i) else groups.last() += i
        end = maxOf(end, g.end(vertical))
    }
    return groups
}

private fun OcrTextBlock.along(lines: List<Int>): List<List<Int>> {
    val geometries = geometries() ?: return listOf(lines)
    val sorted = lines.sortedBy { geometries[it].from(vertical) }
    val groups = mutableListOf(mutableListOf(sorted.first()))
    var end = geometries[sorted.first()].to(vertical)
    var size = geometries[sorted.first()].size(vertical)
    for (i in sorted.drop(1)) {
        val g = geometries[i]
        val narrower = minOf(size, g.size(vertical))
        val apart = g.from(vertical) - end >= narrower * SPLIT_GAP
        if (apart) {
            groups += mutableListOf(i)
            size = g.size(vertical)
        } else {
            groups.last() += i
            size = maxOf(size, g.size(vertical))
        }
        end = if (apart) g.to(vertical) else maxOf(end, g.to(vertical))
    }
    return groups
}

private fun OcrTextBlock.groups(): List<List<Int>> =
    sideBySide(lines.indices.toList()).flatMap { along(it) }.map { it.sorted() }

fun OcrTextBlock.splitsApart(): Boolean = groups().size > 1

fun OcrTextBlock.splitApart(): List<OcrTextBlock> {
    val groups = groups()
    if (groups.size == 1) return listOf(this)
    return groups.map { keepingLines(it) }
}

private fun OcrTextBlock.keepingLines(group: List<Int>): OcrTextBlock {
    val part = group.map { lineGeometries!![it] }
    val lens = lensLines?.takeIf { it.size == lines.size }
    return copy(
        xmin = part.minOf { it.xmin },
        ymin = part.minOf { it.ymin },
        xmax = part.maxOf { it.xmax },
        ymax = part.maxOf { it.ymax },
        lines = group.map { lines[it] },
        lineGeometries = part,
        lensLines = lens?.let { l -> group.map { l[it] } },
    )
}

private val OcrLineGeometry.area get() = (xmax - xmin) * (ymax - ymin)

private fun OcrLineGeometry.obscuresText(page: List<OcrLineGeometry>): Boolean =
    area >= 0.08f && page.count {
        it.area > 0f && it.area < area / 8 &&
            (it.xmin + it.xmax) / 2 in xmin..xmax && (it.ymin + it.ymax) / 2 in ymin..ymax
    } >= 2

fun List<OcrTextBlock>.overlayBlocks(): List<OcrTextBlock> {
    fun OcrTextBlock.boxes() = lineGeometries?.takeIf { it.size == lines.size }
        ?: listOf(OcrLineGeometry(xmin, ymin, xmax, ymax))

    val page = flatMap { it.boxes() }
    return mapNotNull { block ->
        val boxes = block.boxes()
        if (boxes.size != block.lines.size) return@mapNotNull block
        val kept = boxes.indices.filterNot { boxes[it].obscuresText(page) }
        when {
            kept.size == boxes.size -> block
            kept.isEmpty() -> null
            else -> block.keepingLines(kept)
        }
    }
}
