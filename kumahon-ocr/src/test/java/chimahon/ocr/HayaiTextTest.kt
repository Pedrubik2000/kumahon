package chimahon.ocr

import com.sun.net.httpserver.HttpServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.InetSocketAddress

class HayaiTextTest {
    private fun block(vararg lines: String) = OcrTextBlock(0.1f, 0.2f, 0.3f, 0.6f, lines.toList(), vertical = true,
        lineGeometries = lines.map { OcrLineGeometry(0f, 0f, 1f, 1f) })

    @Test
    fun `one line takes the whole text`() {
        block("お父様父様").withHayaiText("お父様の\n").lines shouldBe listOf("お父様の")
    }

    @Test
    fun `lines keep their count and share the text by their old lengths`() {
        val out = block("僕はお父様", "父様の", "期待に応えるように", "つくられた").withHayaiText("僕はお父様の期待に応えるようにつくられた")
        out.lines.size shouldBe 4
        out.lines.joinToString("") shouldBe "僕はお父様の期待に応えるようにつくられた"
        out.lines.first() shouldBe "僕はお父様"
        out.lines.last() shouldBe "つくられた"
    }

    @Test
    fun `columns follow the matching characters, not the old lengths`() {
        block("熱帯魚の", "餌に…").withHayaiText("熱帯魚の餌に・・・").lines shouldBe listOf("熱帯魚の", "餌に…")
        block("熱帯魚の", "餌に…").withHayaiText("熱帯魚の餌に...").lines shouldBe listOf("熱帯魚の", "餌に…")
        block("熟帯魚の", "餌に").withHayaiText("熱帯魚の餌に…").lines shouldBe listOf("熱帯魚の", "餌に…")
        block("ご自宅で", "育てるんです", "か?").withHayaiText("ご自宅で育てるんですか？").lines shouldBe listOf("ご自宅で", "育てるんです", "か？")
    }

    @Test
    fun `columns Lens lists out of reading order get their own text`() {
        val col = { x: Float -> OcrLineGeometry(x, 0.1f, x + 0.04f, 0.5f) }
        val b = OcrTextBlock(0.5f, 0.1f, 0.7f, 0.6f, listOf("理不尽芸と", "出落ち芸と", "完璧な融合かと…"), vertical = true,
            lineGeometries = listOf(col(0.6f), col(0.65f), col(0.55f)))
        b.withHayaiText("出落ち芸と理不尽芸と完璧な融合かと...").lines shouldBe listOf("理不尽芸と", "出落ち芸と", "完璧な融合かと…")
    }

    @Test
    fun `an old Hayai page is dropped so it is read again`() {
        var saved = """{"pages":{"1":{"blocks":[],"language":"ja","engine":"hayai"},"2":{"blocks":[],"language":"ja","engine":"hayai2"},"3":{"blocks":[],"language":"ja"},"4":{"blocks":[],"language":"ja","engine":"hayai3"}}}"""
        val storage = object : OcrFileStorage {
            override fun read() = saved
            override fun write(text: String): Boolean { saved = text; return true }
            override fun delete() {}
        }
        OcrFile(storage, kotlinx.serialization.json.Json { ignoreUnknownKeys = true }).load()!!.pages.keys shouldBe setOf(3, 4)
    }

    @Test
    fun `fewer characters than lines leaves the last lines empty`() {
        block("あ", "い", "う").withHayaiText("え!").lines shouldBe listOf("え", "!", "")
    }

    @Test
    fun `an empty reading keeps the Lens text`() {
        val b = block("今日から")
        b.withHayaiText("  ") shouldBe b
        withHayaiTexts(listOf(b, block("ここか")), listOf("今日から!?")).map { it.lines } shouldBe listOf(listOf("今日から!?"), listOf("ここか"))
    }

    @Test
    fun `crop rect pads six percent and stays on the page`() {
        hayaiCropRect(OcrTextBlock(0f, 0.5f, 0.5f, 1f, listOf("x")), 1000, 1000)!!.toList() shouldBe listOf(0, 470, 530, 1000)
        hayaiCropRect(OcrTextBlock(0.5f, 0.5f, 0.5f, 0.5f, listOf("x")), 3, 3) shouldBe null
    }

    @Test
    fun `the PC gets the page and the boxes and answers one text per box`() {
        var boxes: String? = null
        var token: String? = null
        var size = 0
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/hayai") { ex ->
            boxes = ex.requestHeaders.getFirst("X-Boxes")
            token = ex.requestHeaders.getFirst("X-Token")
            size = ex.requestBody.readBytes().size
            val reply = """{"texts": ["一", "二"]}""".toByteArray()
            ex.sendResponseHeaders(200, reply.size.toLong())
            ex.responseBody.use { it.write(reply) }
        }
        server.start()
        try {
            val host = "127.0.0.1:${server.address.port}"
            val texts = readWithHayaiOnPc(OkHttpClient(), host, "tok", ByteArray(7), listOf(block("a"), block("b")))
            texts shouldBe listOf("一", "二")
            boxes shouldBe "[[0.1,0.2,0.3,0.6],[0.1,0.2,0.3,0.6]]"
            token shouldBe "tok"
            size shouldBe 7
            shouldThrow<IllegalStateException> { readWithHayaiOnPc(OkHttpClient(), host, "tok", ByteArray(1), listOf(block("a"))) }
        } finally {
            server.stop(0)
        }
    }
}
