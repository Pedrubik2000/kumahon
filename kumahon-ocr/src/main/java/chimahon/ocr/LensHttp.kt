@file:OptIn(ExperimentalSerializationApi::class)

package chimahon.ocr

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.protobuf.ProtoBuf
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.random.Random

data class ProcessedImage(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
)

class LensHttp(
    httpClient: OkHttpClient = OkHttpClient(),
    private val apiKey: String = DEFAULT_API_KEY,
    private val endpoint: String = LENS_CRUPLOAD_ENDPOINT,
    private val warn: (String) -> Unit = {},
    private val info: (String) -> Unit = {},
) {
    private val client = httpClient.newBuilder()
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    fun rawChunk(
        image: ProcessedImage,
        width: Int,
        height: Int,
        globalY: Int,
        fullWidth: Int,
        fullHeight: Int,
        language: OcrLanguage,
    ): RawChunk = RawChunk(
        lines = LensMerger.flattenToPixelLines(send(image, language.bcp47), width, height, language),
        width = width,
        height = height,
        globalY = globalY,
        fullWidth = fullWidth,
        fullHeight = fullHeight,
    )

    fun send(image: ProcessedImage, lang: String?): LensResult {
        val payloadBytes = ProtoBuf.encodeToByteArray(LensOverlayServerRequest.serializer(), request(image, lang, Random.nextLong() and Long.MAX_VALUE))
        val respBytes = callApi(payloadBytes)
        val response = ProtoBuf.decodeFromByteArray(LensOverlayServerResponse.serializer(), respBytes)
        return parseResponse(response)
    }

    private fun callApi(requestBytes: ByteArray): ByteArray {
        val httpRequest = Request.Builder()
            .url(endpoint)
            .header("Content-Type", "application/x-protobuf")
            .header("X-Goog-Api-Key", apiKey)
            .header("User-Agent", DEFAULT_USER_AGENT)
            .post(requestBytes.toRequestBody(PROTOBUF_MEDIA_TYPE))
            .build()

        client.newCall(httpRequest).execute().use { response ->
            if (!response.isSuccessful) {
                warn("Lens HTTP ${response.code} (request ${requestBytes.size}B)")
                throw IOException("Glens API error ${response.code}: ${response.body.string()}")
            }
            val body = response.body.bytes()
            info("Lens HTTP ${response.code} request=${requestBytes.size}B response=${body.size}B")
            return body
        }
    }

    private fun parseResponse(response: LensOverlayServerResponse): LensResult {
        val paragraphList = mutableListOf<Paragraph>()
        val fullTextBuf = StringBuilder()

        response.objectsResponse?.text?.textLayout?.paragraphs?.forEach { p ->
            val parsed = parseParagraph(p)
            fullTextBuf.append(parsed.text).append('\n')
            paragraphList.add(parsed)
        }

        return LensResult(
            fullText = fullTextBuf.trim().toString(),
            paragraphs = paragraphList,
            translation = extractTranslation(response),
        )
    }

    private fun parseParagraph(p: TextLayoutParagraph): Paragraph {
        val lines = p.lines.map { parseLine(it) }
        return Paragraph(
            text = lines.joinToString("\n") { it.text },
            lines = lines,
            geometry = p.geometry?.boundingBox?.let { toGeometryData(it) },
        )
    }

    private fun parseLine(l: TextLayoutLine): Line {
        val words = l.words.map { parseWord(it) }
        return Line(
            text = words.joinToString("") { it.text + it.separator }.trim(),
            words = words,
            geometry = l.geometry?.boundingBox?.let { toGeometryData(it) },
        )
    }

    private fun parseWord(w: TextLayoutWord): Word = Word(
        text = w.plainText,
        separator = w.textSeparator ?: "",
        geometry = w.geometry?.boundingBox?.let { toGeometryData(it) },
    )

    private fun toGeometryData(box: CenterRotatedBox): GeometryData = GeometryData(
        centerX = box.centerX,
        centerY = box.centerY,
        width = box.width,
        height = box.height,
        rotationZ = box.rotationZ,
        angleDeg = Math.toDegrees(box.rotationZ.toDouble()).toFloat(),
    )

    private fun extractTranslation(response: LensOverlayServerResponse): String? {
        val parts = response.objectsResponse?.deepGleams
            ?.mapNotNull { gleam ->
                val t = gleam.translation ?: return@mapNotNull null
                if (t.status?.code == TRANSLATION_SUCCESS && t.translation.isNotEmpty()) {
                    t.translation
                } else {
                    null
                }
            }
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        return parts.joinToString("\n")
    }

    companion object {
        private val PROTOBUF_MEDIA_TYPE = "application/x-protobuf".toMediaType()
        private const val DEFAULT_LANGUAGE = "en"
        private const val PLATFORM_WEB = 3
        private const val SURFACE_CHROMIUM = 4
        private const val TRANSLATION_SUCCESS = 1

        fun request(image: ProcessedImage, lang: String?, uuid: Long) = LensOverlayServerRequest(
            objectsRequest = LensOverlayObjectsRequest(
                requestContext = LensOverlayRequestContext(
                    requestId = LensOverlayRequestId(
                        uuid = uuid,
                        sequenceId = 1,
                        imageSequenceId = 1,
                    ),
                    clientContext = LensOverlayClientContext(
                        platform = PLATFORM_WEB,
                        surface = SURFACE_CHROMIUM,
                        localeContext = LocaleContext(
                            language = lang?.ifBlank { null } ?: DEFAULT_LANGUAGE,
                            region = DEFAULT_CLIENT_REGION,
                            timeZone = DEFAULT_CLIENT_TIME_ZONE,
                        ),
                    ),
                ),
                imageData = ImageData(
                    payload = ImagePayload(imageBytes = image.bytes),
                    imageMetadata = ImageMetadata(width = image.width, height = image.height),
                ),
            ),
        )
    }
}
