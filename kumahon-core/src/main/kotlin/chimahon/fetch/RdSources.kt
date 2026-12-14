package chimahon.fetch

import eu.kanade.tachiyomi.source.online.all.ExcnnParser
import eu.kanade.tachiyomi.source.online.all.NyaaParser
import eu.kanade.tachiyomi.source.online.all.PostFile
import eu.kanade.tachiyomi.source.online.all.WpRawParser
import eu.kanade.tachiyomi.source.online.all.WpRawSites
import eu.kanade.tachiyomi.source.online.all.X3dlParser
import kumahub.torrent.Magnet
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

class Hit(val title: String, val url: String, val extra: String = "")

class RdSource(
    val id: Long,
    val name: String,
    val torrent: Boolean,
    val search: (OkHttpClient, String) -> List<Hit>,
    val files: (OkHttpClient, Hit) -> List<PostFile>,
)

object RdSources {
    const val NYAA = 5L
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

    private fun body(c: OkHttpClient, req: Request.Builder): String =
        c.newCall(req.header("User-Agent", UA).build()).execute().use { r ->
            check(r.isSuccessful) { "HTTP ${r.code}" }
            r.body.string()
        }

    private fun get(c: OkHttpClient, url: String) = body(c, Request.Builder().url(url))

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private val excnn = RdSource(
        2, "Excnn", false,
        { c, q ->
            val form = FormBody.Builder().add("do", "search").add("subaction", "search").add("story", q)
                .add("search_start", "1").add("result_from", "1").build()
            ExcnnParser.parseList(body(c, Request.Builder().url("${ExcnnParser.BASE}/index.php?do=search").post(form))).first.map { Hit(it.title, it.url) }
        },
        { c, h ->
            ExcnnParser.parsePost(get(c, h.url)).volumes.map { PostFile(it.label, listOf(it.link) + it.mirrors) }.reversed()
        },
    )

    private val x3dl = RdSource(
        1, "X3DL", false,
        { c, q -> X3dlParser.parseList(get(c, "${X3dlParser.BASE}/?s=${enc(q)}")).first.map { Hit(it.title, it.url) } },
        { c, h -> X3dlParser.parsePost(get(c, h.url)).volumes.map { PostFile(it.label, listOf(it.link) + it.mirrors, size = it.size) } },
    )

    private fun wp(id: Long, name: String, site: WpRawParser.Site) = RdSource(
        id, name, false,
        { c, q -> WpRawParser.parseList(site, get(c, "${site.baseUrl}/?s=${enc(q)}")).first.map { Hit(it.title, it.url) } },
        { c, h -> WpRawParser.parsePost(site, get(c, h.url)).volumes.map { PostFile(it.label, listOf(it.link) + it.mirrors, size = it.size) } },
    )

    private val nyaa = RdSource(
        NYAA, "Nyaa (raw manga)", true,
        { c, q ->
            NyaaParser.parseRss(get(c, "https://nyaa.si/?page=rss&c=3_3&f=0&p=1&q=${enc(q)}"))
                .map { Hit(it.title, it.url + "#" + it.hash, it.description) }
        },
        { _, h ->
            val (size, seeders) = NyaaParser.sizeAndSeeders(h.extra)
            listOf(PostFile(h.title, listOf(Magnet(h.url.substringAfter('#'), emptyList()).uri()), seeders, size))
        },
    )

    val all = listOf(
        x3dl, excnn, wp(3, "Rawxt", WpRawSites.RAWXT), wp(4, "Manga Zone", WpRawSites.MANGA_ZONE), nyaa,
        wp(6, "BsZip", WpRawSites.BSZIP), wp(7, "A-Z Manga", WpRawSites.A_ZMANGA),
    )

    fun byId(id: Long) = all.firstOrNull { it.id == id }
}
