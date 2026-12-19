package chimahon.ocr

private const val SPLIT_GAP = 1.5f

private fun OcrLineGeometry.from(vertical: Boolean) = if (vertical) xmin else ymin

private fun OcrLineGeometry.to(vertical: Boolean) = if (vertical) xmax else ymax

private fun OcrLineGeometry.size(vertical: Boolean) = to(vertical) - from(vertical)

private fun OcrTextBlock.groups(): List<List<Int>> {
    val geometries = lineGeometries?.takeIf { it.size == lines.size && it.size >= 2 } ?: return listOf(lines.indices.toList())
    val sorted = geometries.indices.sortedBy { geometries[it].from(vertical) }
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
    return groups.map { it.sorted() }
}

fun OcrTextBlock.splitsApart(): Boolean = groups().size > 1

fun OcrTextBlock.splitApart(): List<OcrTextBlock> {
    val groups = groups()
    if (groups.size == 1) return listOf(this)
    val geometries = lineGeometries!!
    val lens = lensLines?.takeIf { it.size == lines.size }
    return groups.map { group ->
        val part = group.map { geometries[it] }
        copy(
            xmin = part.minOf { it.xmin },
            ymin = part.minOf { it.ymin },
            xmax = part.maxOf { it.xmax },
            ymax = part.maxOf { it.ymax },
            lines = group.map { lines[it] },
            lineGeometries = part,
            lensLines = lens?.let { l -> group.map { l[it] } },
        )
    }
}
