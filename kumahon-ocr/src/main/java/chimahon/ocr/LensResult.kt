package chimahon.ocr

data class LensResult(
    val fullText: String,
    val paragraphs: List<Paragraph>,
    val translation: String?,
)

data class Paragraph(
    val text: String,
    val lines: List<Line>,
    val geometry: GeometryData?,
)

data class Line(
    val text: String,
    val words: List<Word>,
    val geometry: GeometryData?,
)

data class Word(
    val text: String,
    val separator: String,
    val geometry: GeometryData?,
)

data class GeometryData(
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float,
    val rotationZ: Float,
    val angleDeg: Float,
)

