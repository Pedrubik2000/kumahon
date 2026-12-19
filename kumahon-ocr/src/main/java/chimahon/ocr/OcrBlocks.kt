package chimahon.ocr

fun List<OcrResult>.toTextBlocks(language: String = ""): List<OcrTextBlock> = flatMap { r ->
    val bbox = r.tightBoundingBox
    val xmin = bbox.x.toFloat().coerceIn(0f, 1f)
    val ymin = bbox.y.toFloat().coerceIn(0f, 1f)
    val xmax = (bbox.x + bbox.width).toFloat().coerceIn(0f, 1f)
    val ymax = (bbox.y + bbox.height).toFloat().coerceIn(0f, 1f)
    if (xmax <= xmin || ymax <= ymin) {
        emptyList()
    } else {
        OcrTextBlock(
            xmin = xmin,
            ymin = ymin,
            xmax = xmax,
            ymax = ymax,
            lines = r.text.split("\n").filter { it.isNotBlank() },
            vertical = r.forcedOrientation == "vertical",
            lineGeometries = r.constituentBoxes?.map { b ->
                OcrLineGeometry(
                    xmin = b.x.toFloat().coerceIn(0f, 1f),
                    ymin = b.y.toFloat().coerceIn(0f, 1f),
                    xmax = (b.x + b.width).toFloat().coerceIn(0f, 1f),
                    ymax = (b.y + b.height).toFloat().coerceIn(0f, 1f),
                    rotation = (b.rotation ?: 0.0).toFloat(),
                )
            },
            language = language,
        ).withoutCrossLines().splitApart()
    }
}
