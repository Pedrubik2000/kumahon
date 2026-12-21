package chimahon.anilist

import com.sun.net.httpserver.HttpServer
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.InetSocketAddress

class AniListClientTest {

    private class Seen(val headers: Map<String, List<String>>, val body: String)

    private lateinit var server: HttpServer
    private val seen = mutableListOf<Seen>()
    private var status = 200
    private var reply = "{}"
    private var token: String? = "tok"
    private var expired = 0

    @BeforeEach
    fun start() {
        server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        server.createContext("/") {
            seen += Seen(it.requestHeaders.entries.associate { (k, v) -> k.lowercase() to v }, it.requestBody.readBytes().decodeToString())
            val bytes = reply.toByteArray()
            it.sendResponseHeaders(status, bytes.size.toLong())
            it.responseBody.use { out -> out.write(bytes) }
        }
        server.start()
        status = 200
        reply = "{}"
        token = "tok"
        expired = 0
        seen.clear()
    }

    @AfterEach
    fun stop() = server.stop(0)

    private fun client() = AniListClient(
        OkHttpClient(),
        { token },
        "ua/1",
        onExpired = { expired++ },
        apiUrl = "http://127.0.0.1:${server.address.port}/",
    )

    private fun payload() = Json.parseToJsonElement(seen.single().body).jsonObject

    @Test
    fun `every request is a json POST with the token, the agent and a 10 minute cache header`(): Unit = runBlocking {
        reply = """{"data":{"Viewer":{"id":9,"name":"pedro","mediaListOptions":{"scoreFormat":"POINT_100"}}}}"""
        client().getCurrentUser() shouldBe Triple(9, "POINT_100", "pedro")
        val h = seen.single().headers
        h["authorization"] shouldBe listOf("Bearer tok")
        h["user-agent"] shouldBe listOf("ua/1")
        h["cache-control"] shouldBe listOf("max-age=600")
        h["content-type"] shouldBe listOf("application/json; charset=utf-8")
        payload()["query"].toString().contains("Viewer") shouldBe true
        payload().containsKey("variables") shouldBe false
    }

    @Test
    fun `no token stops the request`() {
        token = null
        val e = assertThrows(Exception::class.java) { runBlocking { client().getCurrentUser() } }
        e.message!!.contains("Not authenticated with Anilist") shouldBe true
        seen.size shouldBe 0
    }

    @Test
    fun `save progress sends the variables and no list id`(): Unit = runBlocking {
        client().saveProgress(77, 12)
        val vars = payload()["variables"]!!.jsonObject
        vars["id"] shouldBe JsonPrimitive(77)
        vars["progress"] shouldBe JsonPrimitive(12)
        payload()["query"].toString().contains("SaveMediaListEntry(mediaId: \$id, progress: \$progress)") shouldBe true
    }

    @Test
    fun `progressOf reads the entry or null`(): Unit = runBlocking {
        reply = """{"data":{"Media":{"mediaListEntry":{"progress":31}}}}"""
        client().progressOf(1) shouldBe 31
        reply = """{"data":{"Media":{"mediaListEntry":null}}}"""
        client().progressOf(1) shouldBe null
    }

    @Test
    fun `add sends progressVolumes for local volumes and returns the entry id`(): Unit = runBlocking {
        reply = """{"data":{"SaveMediaListEntry":{"id":555}}}"""
        client().addLibManga(10, "CURRENT", 4, inVolumes = true, private = false) shouldBe 555L
        val vars = payload()["variables"]!!.jsonObject
        vars["progressVolumes"] shouldBe JsonPrimitive(4)
        vars.containsKey("progress") shouldBe false
        vars["status"] shouldBe JsonPrimitive("CURRENT")
        vars["private"] shouldBe JsonPrimitive(false)
    }

    @Test
    fun `the list is parsed into entries`(): Unit = runBlocking {
        reply = javaClass.getResource("/anilist_list.json")!!.readText()
        AniListLibraryEntry.parseList(client().getMangaListCollection(3)).size shouldBe 6
        payload()["variables"]!!.jsonObject["userId"] shouldBe JsonPrimitive(3)
    }

    @Test
    fun `the list and Discover ask for the status that knows a hiatus`(): Unit = runBlocking {
        reply = """{"data":{"MediaListCollection":{"lists":[{"isCustomList":false,"entries":[{"status":"CURRENT",
            |"media":{"id":99924,"title":{"native":"バイオレンスアクション"},"status":"HIATUS","format":"MANGA"}}]}]}}}""".trimMargin()
        val entry = AniListLibraryEntry.parseList(client().getMangaListCollection(3)).single()
        entry.mediaStatus shouldBe "HIATUS"
        entry.published shouldBe "RELEASING"
        client().mangaById(99924)
        client().mangaDetails(99924)
        seen.size shouldBe 3
        seen.forEach { it.body.contains("status(version: 2)") shouldBe true }
    }

    @Test
    fun `an entry of the user is found with its volumes`(): Unit = runBlocking {
        reply = """{"data":{"Page":{"mediaList":[{"id":8,"status":"CURRENT","scoreRaw":80,"progress":5,"progressVolumes":2,
            |"startedAt":{"year":2026,"month":1,"day":2},"completedAt":{"year":null,"month":null,"day":null},"private":false,
            |"media":{"id":10,"title":{"userPreferred":"T"},"coverImage":{"large":"c"},"format":"MANGA","status":"RELEASING",
            |"chapters":null,"description":null,"startDate":{"year":2020,"month":null,"day":null},
            |"staff":{"edges":[{"role":"Story","node":{"name":{"full":"A","userPreferred":null,"native":null}}}]}}}]}}}""".trimMargin()
        val item = client().findLibMangaItem(10, 3)!!
        item.progressVolumes shouldBe 2
        item.toALUserManga().let { it.libraryId to it.chaptersRead } shouldBe (8L to 5)
        item.toALUserManga().manga.staff.edges.single().node.name() shouldBe "A"
        val vars = payload()["variables"]!!.jsonObject
        vars["id"] shouldBe JsonPrimitive(3)
        vars["manga_id"] shouldBe JsonPrimitive(10)
    }

    @Test
    fun `an invalid token calls onExpired and a 401 only throws`() {
        reply = """{"errors":[{"message":"Invalid token","status":400}]}"""
        assertThrows(Exception::class.java) { runBlocking { client().saveProgress(1, 1) } }.message shouldBe
            "AniList token expired, please login again"
        expired shouldBe 1
        reply = """{"errors":[{"message":"Unauthorized","status":401}]}"""
        assertThrows(Exception::class.java) { runBlocking { client().saveProgress(1, 1) } }.message shouldBe
            "AniList token expired, please login again"
        expired shouldBe 1
        reply = """{"errors":[{"message":"Not found"}]}"""
        assertThrows(Exception::class.java) { runBlocking { client().saveProgress(1, 1) } }.message shouldBe "Not found"
    }

    @Test
    fun `a failed status becomes the http error`() {
        status = 500
        val e = assertThrows(AniListHttpException::class.java) { runBlocking { client().saveProgress(1, 1) } }
        e.code shouldBe 500
        e.message shouldBe "HTTP error 500"
    }

    @Test
    fun `update sends progress only unless local, dates as parts`() {
        val chapters = updateMangaPayload(7, 47, false, "CURRENT", 80, 0, 0, true)["variables"]!!.jsonObject
        chapters["progress"] shouldBe JsonPrimitive(47)
        chapters.containsKey("progressVolumes") shouldBe false
        chapters["listId"] shouldBe JsonPrimitive(7)
        updateMangaPayload(null, 47, false, "CURRENT", 80, 0, 0, true)["variables"]!!.jsonObject["listId"] shouldBe JsonNull
        chapters["private"] shouldBe JsonPrimitive(true)
        chapters["startedAt"]!!.jsonObject["year"].toString() shouldBe "null"
        val local = updateMangaPayload(7, 12, true, "CURRENT", 80, 86_400_000L * 400, 0, false)
        local["variables"]!!.jsonObject["progressVolumes"] shouldBe JsonPrimitive(12)
        local["variables"]!!.jsonObject.containsKey("progress") shouldBe false
        local["query"].toString().contains("progressVolumes: \$progressVolumes") shouldBe true
        local["query"].toString().contains("\$progress:") shouldBe false
        local["variables"]!!.jsonObject["startedAt"]!!.jsonObject["year"] shouldBe JsonPrimitive(1971)
    }
}
