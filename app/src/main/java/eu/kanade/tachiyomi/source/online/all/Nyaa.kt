package eu.kanade.tachiyomi.source.online.all

import android.net.Uri
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import kumahub.torrent.Magnet
import okhttp3.Response
import rx.Observable

/**
 * nyaa.si "Literature - Raw" through its RSS (the HTML pages come back empty for a plain client). One torrent = one
 * entry with one chapter, its magnet; the info hash rides in the manga url ("/view/<id>#<hash>"), so details and
 * the chapter need no network call and survive a library refresh.
 */
class Nyaa : HttpSource(), RealDebridSource {
    override val name = "Nyaa (raw manga)"
    override val lang = "ja"
    override val baseUrl = "https://nyaa.si"
    override val supportsLatest = true

    override fun popularMangaRequest(page: Int) = GET("$baseUrl/?page=rss&c=3_3&f=0&p=$page", headers)

    override fun popularMangaParse(response: Response) = mangasPage(response)

    override fun latestUpdatesRequest(page: Int) = popularMangaRequest(page)

    override fun latestUpdatesParse(response: Response) = mangasPage(response)

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList) =
        GET("$baseUrl/?page=rss&c=3_3&f=0&p=$page&q=${Uri.encode(query)}", headers)

    override fun searchMangaParse(response: Response) = mangasPage(response)

    private fun mangasPage(response: Response): MangasPage {
        val entries = NyaaParser.parseRss(response.body.string())
        return MangasPage(
            entries.map { e ->
                SManga.create().apply {
                    url = e.url.removePrefix(baseUrl) + "#" + e.hash
                    title = e.title
                    description = e.description
                    initialized = true
                }
            },
            entries.size == PAGE_SIZE,
        )
    }

    @Deprecated("Use the combined suspend API instead", replaceWith = ReplaceWith("getMangaUpdate"))
    override fun fetchMangaDetails(manga: SManga): Observable<SManga> =
        Observable.just(manga.apply { initialized = true })

    @Deprecated("Use the combined suspend API instead", replaceWith = ReplaceWith("getMangaUpdate"))
    override fun fetchChapterList(manga: SManga): Observable<List<SChapter>> = Observable.just(
        listOf(
            SChapter.create().apply {
                url = Magnet(manga.url.substringAfter('#'), emptyList()).uri()
                name = manga.title
                chapter_number = 1f
            },
        ),
    )

    // the search result carries everything (see fetchChapterList): no network call
    override suspend fun files(post: SManga): List<PostFile> {
        val (size, seeders) = NyaaParser.sizeAndSeeders(post.description.orEmpty())
        return listOf(
            PostFile(post.title, listOf(Magnet(post.url.substringAfter('#'), emptyList()).uri()), seeders, size),
        )
    }

    override fun getMangaUrl(manga: SManga) = baseUrl + manga.url.substringBefore('#')

    override fun getChapterUrl(chapter: SChapter) = chapter.url

    override suspend fun getPageList(chapter: SChapter): List<Page> =
        throw Exception("Nyaa torrents are imported through Real-Debrid: tap the volume")

    companion object {
        private const val PAGE_SIZE = 75
    }
}
