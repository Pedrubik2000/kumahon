package chimahon.anilist

import com.sun.net.httpserver.HttpServer
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.InetSocketAddress

class SearchTitlesTest {
    @Test
    fun `search titles reads the id and the three spellings and sends the search text`(): Unit {
        var body = ""
        val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        server.createContext("/") {
            body = it.requestBody.readBytes().decodeToString()
            val reply = """{"data":{"Page":{"media":[{"id":101,"title":{"romaji":"Jibaku","english":null,"native":"地縛"}},{"id":"x","title":null}]}}}""".toByteArray()
            it.sendResponseHeaders(200, reply.size.toLong())
            it.responseBody.use { out -> out.write(reply) }
        }
        server.start()
        try {
            val client = AniListClient(OkHttpClient(), { "tok" }, "ua/1", apiUrl = "http://127.0.0.1:${server.address.port}/")
            val found = runBlocking { client.searchTitles("Hanako") }
            found.size shouldBe 1
            found[0].id shouldBe 101L
            found[0].titles shouldBe listOf("地縛", "Jibaku")
            body.contains("Hanako") shouldBe true
        } finally {
            server.stop(0)
        }
    }
}
