package eu.kanade.tachiyomi.source.online.all

object WpRawSites {
    val MANGA_ZONE = WpRawParser.Site("https://www.manga-zone.org", oldestFirst = true)
    val BSZIP = WpRawParser.Site(
        "https://bszip.com",
        titleLink = "h1 a[href$=.html]",
        cover = "div.bs-thumbnail img[src]",
    )
    val RAWXT = WpRawParser.Site("http://rawxt-scan.com")
    val A_ZMANGA = WpRawParser.Site("https://www.a-zmanga.net")
    val MANGA_ZIP = WpRawParser.Site("https://manga-zip.is", titleLink = "h2 a[rel=bookmark]")
}
