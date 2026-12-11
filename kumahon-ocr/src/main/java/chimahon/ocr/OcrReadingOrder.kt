package chimahon.ocr

fun OcrTextBlock.orderedLineIndices(): List<Int> {
    val geometries = lineGeometries
    if (lines.size <= 1 || geometries == null || geometries.size != lines.size) {
        return lines.indices.toList()
    }

    val across = if (vertical) {
        lines.indices.sortedByDescending { geometries[it].centerX }
    } else {
        lines.indices.sortedBy { geometries[it].centerY }
    }
    val groups = mutableListOf<MutableList<Int>>()
    for (index in across) {
        val anchor = groups.lastOrNull()?.first()?.let { geometries[it] }
        if (anchor != null && sameColumnOrRow(anchor, geometries[index], vertical)) {
            groups.last().add(index)
        } else {
            groups.add(mutableListOf(index))
        }
    }
    return groups.flatMap { group ->
        if (vertical) group.sortedBy { geometries[it].ymin } else group.sortedBy { geometries[it].xmin }
    }
}

private fun sameColumnOrRow(a: OcrLineGeometry, b: OcrLineGeometry, vertical: Boolean): Boolean =
    if (vertical) {
        b.centerX in a.xmin..a.xmax || a.centerX in b.xmin..b.xmax
    } else {
        b.centerY in a.ymin..a.ymax || a.centerY in b.ymin..b.ymax
    }

private val OcrLineGeometry.centerX: Float
    get() = (xmin + xmax) / 2f

private val OcrLineGeometry.centerY: Float
    get() = (ymin + ymax) / 2f

