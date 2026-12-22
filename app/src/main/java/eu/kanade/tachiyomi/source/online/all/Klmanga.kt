package eu.kanade.tachiyomi.source.online.all

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.newCachelessCallWithProgress
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.online.ResolvableSource
import eu.kanade.tachiyomi.source.online.UriType
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Response
import org.jsoup.Jsoup
import java.io.IOException

open class Klmanga : HttpSource(), ResolvableSource, ChapterSource {
    override val name = "Klmanga"
    override val lang = "ja"
    override val baseUrl = KlmangaParser.origin
    override val supportsLatest = false
    private val imageClient by lazy { client.klmangaImages() }

    private fun sharedPath(uri: String): String? {
        val url = uri.trim().toHttpUrlOrNull() ?: return null
        if (url.scheme != "https" || url.host != baseUrl.toHttpUrl().host || url.port != 443) return null
        val path = url.pathSegments.joinToString("/").trimEnd('/')
        if (!Regex("""manga-raw/[^/?#]+/chapter-\d+(?:[.-]\d+)?""").matches(path)) return null
        return "/$path/"
    }

    override fun getUriType(uri: String) = if (sharedPath(uri) == null) UriType.Unknown else UriType.Chapter

    override suspend fun getChapter(uri: String): SChapter? {
        val path = sharedPath(uri) ?: return null
        return SChapter.create().apply { url = path }
    }

    override suspend fun getManga(uri: String): SManga? {
        val path = sharedPath(uri)?.substringBeforeLast("/chapter-") ?: return null
        return try {
            client.newCall(GET("$baseUrl$path/", headers)).awaitSuccess().use {
                mangaDetailsParse(it).apply { url = "$path/" }
            }
        } catch (_: IOException) {
            null
        }
    }

    override fun popularMangaRequest(page: Int) = GET(baseUrl, headers)

    override fun popularMangaParse(response: Response) = searchMangaParse(response)

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList) =
        GET(baseUrl.toHttpUrl().newBuilder().addQueryParameter("s", query).build(), headers)

    override fun searchMangaParse(response: Response) = MangasPage(
        KlmangaParser.search(response.body.string()).map { series ->
            SManga.create().apply {
                setUrlWithoutDomain(series.url)
                title = series.title
            }
        },
        false,
    )

    override fun mangaDetailsParse(response: Response): SManga {
        val doc = Jsoup.parse(response.body.string())
        return SManga.create().apply {
            title = doc.select("h1.name").text().substringBefore(" (Raw").trim()
            if (title.isEmpty()) throw IOException("Klmanga series not found")
            thumbnail_url = doc.selectFirst("meta[property=og:image]")?.attr("content")
            initialized = true
        }
    }

    override fun chapterListParse(response: Response): List<SChapter> {
        val series = KlmangaParser.Series("", response.request.url.toString())
        return KlmangaParser.chapters(response.body.string(), series).map { entry ->
            SChapter.create().apply {
                setUrlWithoutDomain(entry.url)
                name = "Chapter ${entry.number}"
                chapter_number = entry.number.toFloat()
            }
        }.sortedByDescending { it.chapter_number }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val request = pageListRequest(chapter)
        val id = client.newCall(request).awaitSuccess().use {
            KlmangaParser.readingChapter(it.body.string())
        } ?: throw IOException("Klmanga chapter not found")
        val referer = request.url.toString()
        val ajax = headers.newBuilder().set("Referer", referer).set("X-Requested-With", "XMLHttpRequest").build()
        return chapterImages { index, content ->
            val body = FormBody.Builder()
                .add("action", "z_do_ajax")
                .add("_action", "decode_images")
                .add("reading_chapter", id)
                .add("img_index", index.toString())
                .add("content", content)
                .build()
            client.newCall(POST("$baseUrl/wp-admin/admin-ajax.php", ajax, body)).awaitSuccess().use {
                it.body.string()
            }
        }.mapIndexed { index, url -> Page(index, referer, url) }
    }

    override fun imageRequest(page: Page) =
        GET(requireNotNull(page.imageUrl), headers.newBuilder().set("Referer", page.url).build())

    override suspend fun getImage(page: Page): Response {
        val request = imageRequest(page)
        if (!request.url.host.endsWith(".pubg-img.si")) return super.getImage(page)
        return imageClient.newCachelessCallWithProgress(request, page).awaitSuccess()
    }
}

internal suspend fun chapterImages(fetch: suspend (Int, String) -> String): List<String> {
    val images = mutableListOf<String>()
    val content = StringBuilder()
    repeat(30) {
        val batch = Json.parseToJsonElement(fetch(images.size, content.toString())).jsonObject
        val fragment = batch.getValue("mes").jsonPrimitive.content
        val pages = KlmangaParser.pages(fragment)
        images.addAll(pages)
        if (pages.isEmpty() || images.size != batch.getValue("img_index").jsonPrimitive.int) {
            throw IOException("Incomplete Klmanga page list")
        }
        when (batch.getValue("going").jsonPrimitive.int) {
            0 -> return images
            1 -> {
                content.append(fragment)
                delay(batch.getValue("next_timeout").jsonPrimitive.int.toLong().coerceIn(1200L, 30000L))
            }
            else -> throw IOException("Unexpected Klmanga page response")
        }
    }
    throw IOException("Klmanga page list did not finish")
}
