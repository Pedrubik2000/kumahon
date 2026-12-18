package chimahon.ocr

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

@Serializable
data class OcrLineGeometry(
    val xmin: Float,
    val ymin: Float,
    val xmax: Float,
    val ymax: Float,
    val rotation: Float = 0f,
)

@Serializable
data class OcrPageData(
    val blocks: List<OcrTextBlock>,
    val language: String,
    val version: Int = 2,
    val engine: String = "",
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class OcrTextBlock(
    val xmin: Float,
    val ymin: Float,
    val xmax: Float,
    val ymax: Float,
    val lines: List<String>,
    @EncodeDefault val vertical: Boolean = false,
    val lineGeometries: List<OcrLineGeometry>? = null,
    val language: String = "",
    val lensLines: List<String>? = null,
)
