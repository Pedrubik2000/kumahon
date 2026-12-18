package chimahon.ocr

private const val CROSS_SHAPE = 2f
private const val FREE_COLUMN = 0.6f

private class Span(val from: Float, val to: Float) {
    val size get() = to - from
    val center get() = (from + to) / 2f
}

private fun OcrLineGeometry.across(vertical: Boolean) = if (vertical) Span(xmin, xmax) else Span(ymin, ymax)

private fun OcrLineGeometry.along(vertical: Boolean) = if (vertical) Span(ymin, ymax) else Span(xmin, xmax)

private fun geometry(across: Span, along: Span, vertical: Boolean) =
    if (vertical) OcrLineGeometry(across.from, along.from, across.to, along.to) else OcrLineGeometry(along.from, across.from, along.to, across.to)

fun OcrTextBlock.withoutCrossLines(): OcrTextBlock {
    val geometries = lineGeometries?.takeIf { it.size == lines.size && it.size >= 3 } ?: return this
    val against = geometries.map { it.across(vertical).size > it.along(vertical).size * CROSS_SHAPE }
    val real = geometries.indices.filter { !against[it] }
    val cross = geometries.indices.filter { i ->
        against[i] && real.count { geometries[it].across(vertical).center in geometries[i].across(vertical).from..geometries[i].across(vertical).to } >= 2
    }
    if (cross.isEmpty()) return this
    val kept = geometries.indices.filter { it !in cross }
    val width = kept.map { geometries[it].across(vertical).size }.average().toFloat()
    val first = kept.minOf { geometries[it].across(vertical).from }
    val last = kept.maxOf { geometries[it].across(vertical).to }
    val start = kept.minOf { geometries[it].along(vertical).from }
    val outLines = mutableListOf<String>()
    val outGeometries = mutableListOf<OcrLineGeometry>()
    for (i in geometries.indices) {
        if (i !in cross) {
            outLines += lines[i]
            outGeometries += geometries[i]
            continue
        }
        val strip = geometries[i].across(vertical)
        val along = Span(start, geometries[i].along(vertical).to)
        if (strip.to - last >= width * FREE_COLUMN) {
            outLines += ""
            outGeometries += geometry(Span(maxOf(last, strip.to - width), strip.to), along, vertical)
        }
        if (first - strip.from >= width * FREE_COLUMN) {
            outLines += ""
            outGeometries += geometry(Span(strip.from, minOf(first, strip.from + width)), along, vertical)
        }
    }
    return copy(lines = outLines, lineGeometries = outGeometries, lensLines = null)
}
