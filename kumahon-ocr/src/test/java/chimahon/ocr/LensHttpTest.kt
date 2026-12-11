@file:OptIn(ExperimentalSerializationApi::class)

package chimahon.ocr

import com.sun.net.httpserver.HttpServer
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.InetSocketAddress

class LensHttpTest {
    private val box = Geometry(CenterRotatedBox(0.5f, 0.5f, 0.4f, 0.2f, 0f))
    private val reply = ProtoBuf.encodeToByteArray(
        LensOverlayServerResponse.serializer(),
        LensOverlayServerResponse(
            LensOverlayObjectsResponse(
                text = Text(TextLayout(listOf(TextLayoutParagraph(lines = listOf(TextLayoutLine(words = listOf(TextLayoutWord(plainText = "こんにちは", textSeparator = "")), geometry = box)), geometry = box)))),
            ),
        ),
    )

    private fun <T> serve(block: (String, () -> Triple<ByteArray, String?, String?>) -> T): T {
        var body = ByteArray(0)
        var key: String? = null
        var type: String? = null
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { ex ->
            body = ex.requestBody.readBytes()
            key = ex.requestHeaders.getFirst("X-Goog-Api-Key")
            type = ex.requestHeaders.getFirst("Content-Type")
            ex.sendResponseHeaders(200, reply.size.toLong())
            ex.responseBody.use { it.write(reply) }
        }
        server.start()
        try {
            return block("http://127.0.0.1:${server.address.port}/v1/crupload") { Triple(body, key, type) }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `the request carries the image, size, language and headers`(): Unit = serve { url, seen ->
        val image = ProcessedImage(byteArrayOf(1, 2, 3, 4), 30, 40)
        val result = LensHttp(apiKey = "k", endpoint = url).send(image, "ja")
        val (body, key, type) = seen()
        key shouldBe "k"
        type shouldBe "application/x-protobuf"
        ProtoBuf.encodeToByteArray(LensOverlayServerRequest.serializer(), LensHttp.request(image, "ja", 0L)) shouldBe ProtoBuf.encodeToByteArray(
            LensOverlayServerRequest.serializer(),
            ProtoBuf.decodeFromByteArray(LensOverlayServerRequest.serializer(), body).let { r ->
                r.copy(objectsRequest = r.objectsRequest!!.copy(requestContext = r.objectsRequest!!.requestContext!!.copy(requestId = LensOverlayRequestId(0L, 1, 1))))
            },
        )
        val sent = ProtoBuf.decodeFromByteArray(LensOverlayServerRequest.serializer(), body).objectsRequest!!
        sent.imageData!!.payload!!.imageBytes.toList() shouldBe listOf<Byte>(1, 2, 3, 4)
        sent.imageData!!.imageMetadata!!.let { it.width to it.height } shouldBe (30 to 40)
        sent.requestContext!!.clientContext!!.localeContext!!.language shouldBe "ja"
        sent.requestContext!!.clientContext!!.let { it.platform to it.surface } shouldBe (3 to 4)
        (sent.requestContext!!.requestId!!.uuid >= 0) shouldBe true
        result.paragraphs.single().lines.single().text shouldBe "こんにちは"
    }

    @Test
    fun `a raw chunk merges to the text block`(): Unit = serve { url, _ ->
        val raw = LensHttp(endpoint = url).rawChunk(ProcessedImage(byteArrayOf(1), 10, 10), 1000, 1500, 0, 1000, 1500, OcrLanguage.JAPANESE)
        val merged = mergeRawChunks(listOf(raw), OcrLanguage.JAPANESE).mergedResults
        merged.map { it.text } shouldBe listOf("こんにちは")
        merged.single().tightBoundingBox.x shouldBe (0.3 plusOrMinus 0.01)
    }

    @Test
    fun `a line seen in two chunks is kept once`() {
        val a = OcrResult("same", BoundingBox(0.1, 0.5, 0.2, 0.05))
        dedupeChunkBoundaryResults(listOf(a, a.copy())).size shouldBe 1
        dedupeChunkBoundaryResults(listOf(a, a.copy(text = "other"))).size shouldBe 2
    }
}
