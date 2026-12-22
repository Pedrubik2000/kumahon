package eu.kanade.tachiyomi.ui.glass

import chimahon.anilist.AniListLibraryTag
import chimahon.anilist.AniListLibraryEntry
import eu.kanade.tachiyomi.data.anilist.AniListLibrary
import eu.kanade.tachiyomi.ui.glass.discover.Length
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class GlassTitlesTest {

    private fun entry(id: Long, status: String, volumes: Int? = null, updatedAt: Long = 0, native: String = "t$id", romaji: String? = null) =
        AniListLibraryEntry(mediaId = id, status = status, volumes = volumes, updatedAt = updatedAt, native = native, romaji = romaji)

    private val next = NextVolume(chapterId = 9, name = "Vol. 03", number = 3.0, lastPageRead = 40)

    // 1 every volume here, read yesterday, has a next volume; 2 some here, read today, no next; 3 nothing, planning;
    // 4 some here, volume count unknown, completed; 5 reading, nothing here, updated recently
    private val list = listOf(
        GlassTitle(entry(1, "CURRENT", volumes = 6, updatedAt = 100, native = "お兄ちゃんはおしまい！", romaji = "Onii-chan wa Oshimai!"), 11, 6, 2, lastRead = 1_000, next = next),
        GlassTitle(entry(2, "REPEATING", volumes = 14, updatedAt = 50), 12, 9, 9, lastRead = 2_000),
        GlassTitle(entry(3, "PLANNING", volumes = 3, updatedAt = 900)),
        GlassTitle(entry(4, "COMPLETED", volumes = null), 14, 5, 5, lastRead = 500),
        GlassTitle(entry(5, "CURRENT", volumes = 10, updatedAt = 3_000)),
    )

    private fun ids(l: List<GlassTitle>) = l.map { it.mediaId }

    @Test
    fun `on this tablet buckets`() {
        list.map { GlassTitles.here(it) } shouldBe listOf(Here.EVERY, Here.SOME, Here.NOTHING, Here.SOME, Here.NOTHING)
    }

    @Test
    fun `filter by search, AniList status and tablet`() {
        ids(GlassTitles.filter(list, "", ListFilter.READING, null)) shouldBe listOf(1L, 2L, 5L)
        ids(GlassTitles.filter(list, "", ListFilter.ALL, Here.NOTHING)) shouldBe listOf(3L, 5L)
        ids(GlassTitles.filter(list, "oshimai", ListFilter.ALL, null)) shouldBe listOf(1L) // romaji, any case
        ids(GlassTitles.filter(list, "おしまい", ListFilter.READING, Here.EVERY)) shouldBe listOf(1L)
        ids(GlassTitles.filter(list, "", ListFilter.COMPLETED, Here.SOME)) shouldBe listOf(4L)
    }

    @Test
    fun sort() {
        // last read on the tablet (millis), else AniList updatedAt (seconds → millis)
        ids(GlassTitles.sort(list, GlassSort.LAST_READ)) shouldBe listOf(5L, 3L, 2L, 1L, 4L)
        ids(GlassTitles.sort(list, GlassSort.VOLUMES_HERE)) shouldBe listOf(2L, 1L, 4L, 5L, 3L)
        ids(GlassTitles.sort(list, GlassSort.TITLE)) shouldBe listOf(2L, 3L, 4L, 5L, 1L)
    }

    @Test
    fun hero() {
        // title 2 was read later but has no next volume: title 1 resumes
        GlassTitles.hero(list) shouldBe Hero(list[0], resume = true)
        // the phone pager: every title with a next volume, last read first
        val later = list[1].copy(next = list[0].next)
        GlassTitles.heroes(listOf(list[0], later)) shouldBe listOf(later, list[0])
        val streamed = list[4].copy(next = null, lastRead = Long.MAX_VALUE, chapter = eu.kanade.tachiyomi.ui.glass.title.ChapterResume(9, 90, "228", 3))
        GlassTitles.hero(list.dropLast(1) + streamed) shouldBe Hero(streamed, resume = true)
        // nothing to resume → the most recently updated Reading title, no Resume
        GlassTitles.hero(list.map { it.copy(next = null) }) shouldBe Hero(list[4], resume = false)
        GlassTitles.hero(list.filter { it.entry.status == "PLANNING" }) shouldBe Hero(list[2], resume = false)
        GlassTitles.hero(list.filter { it.entry.status == "COMPLETED" }) shouldBe null
    }

    @Test
    fun `a paused title is not the banner until its lock ends`() {
        val held = GlassTitle(entry(20, "CURRENT", volumes = 9), 120, 3, 2, lastRead = 9_000, next = next)
        GlassTitles.hero(list + held) shouldBe Hero(held, resume = true)
        GlassTitles.hero(list + held, setOf(20L)) shouldBe Hero(list[0], resume = true)
        ids(GlassTitles.heroes(list + held, setOf(20L))) shouldBe listOf(1L)
        GlassTitles.hero(listOf(held, list[2], list[4]), setOf(20L)) shouldBe Hero(list[4], resume = false)
        GlassTitles.hero(listOf(held), setOf(20L)) shouldBe null
    }

    @Test
    fun `with nothing to read in Reading the banner is the first of Plan to read in its order`() {
        val held = GlassTitle(entry(20, "CURRENT", volumes = 9), 120, 3, 2, lastRead = 9_000, next = next)
        val finished = GlassTitle(entry(21, "CURRENT", volumes = 3, updatedAt = 9_999), volumesRead = 3)
        val long = GlassTitle(entry(22, "PLANNING", volumes = 12, updatedAt = 50))
        val short = GlassTitle(entry(23, "PLANNING", volumes = 1, updatedAt = 10))
        val all = listOf(held, finished, long, short)
        fun banner(sort: HomeSort) = GlassTitles.hero(all, setOf(20L), GlassTitles.planning(all, sort))
        banner(HomeSort.ADDED) shouldBe Hero(long, resume = false)
        banner(HomeSort.SHORTEST) shouldBe Hero(short, resume = false)
        GlassTitles.hero(listOf(held, finished), setOf(20L)) shouldBe Hero(finished, resume = false)
    }

    @Test
    fun `paused titles do not use up the five banner places`() {
        val held = (1L..6L).toSet()
        val titles = (1L..12L).map { GlassTitle(entry(it, "CURRENT", volumes = 9), it, 3, 2, lastRead = 100 - it, next = next) }
        ids(GlassTitles.heroCandidates(titles, held) { true }.take(5)) shouldBe listOf(7L, 8L, 9L, 10L, 11L)
        ids(GlassTitles.heroCandidates(titles) { true }.take(5)) shouldBe listOf(1L, 2L, 3L, 4L, 5L)
    }

    @Test
    fun `a title with every published volume read is last in both orders, also with its volumes deleted`() {
        val deleted = GlassTitle(entry(6, "CURRENT", volumes = 3), localMangaId = 16, volumesRead = 3, lastRead = 9_000)
        val releasing = GlassTitle(entry(7, "CURRENT"), volumesRead = 4, countSoFar = 4, readElsewhere = 8_000)
        val hereRead = GlassTitle(entry(8, "CURRENT", volumes = 9), 18, 3, 3, lastRead = 2_000)
        val open = GlassTitle(entry(1, "CURRENT", volumes = 6), 11, 6, 2, lastRead = 1_000)
        val held = GlassTitle(entry(2, "CURRENT", volumes = 6), 12, 6, 2, lastRead = 8_500)
        val all = listOf(deleted, releasing, hereRead, held, open)
        val paused = { t: GlassTitle -> t.mediaId == 2L }
        ids(GlassTitles.reading(all, HomeSort.RECENT, paused)) shouldBe listOf(1L, 2L, 8L, 6L, 7L)
        ids(GlassTitles.reading(all, HomeSort.CATCH_UP, paused)).takeLast(3) shouldBe listOf(2L, 6L, 7L)
        ids(GlassTitles.reading(listOf(releasing.copy(countSoFar = 5), open))) shouldBe listOf(7L, 1L)
    }

    @Test
    fun `hero candidates, also on a fresh install with nothing read here`() {
        // read here first (latest first), then Reading titles here never read here, newest AniList update first
        val fresh = GlassTitle(entry(6, "CURRENT", volumes = 9, updatedAt = 4_000), 16, 3, 0)
        val older = GlassTitle(entry(7, "CURRENT", volumes = 9, updatedAt = 10), 17, 3, 0)
        val planned = GlassTitle(entry(8, "PLANNING", volumes = 9), 18, 3, 0)
        val candidates = GlassTitles.heroCandidates(list + listOf(older, fresh, planned)) { true }
        ids(candidates) shouldBe listOf(2L, 1L, 4L, 6L, 7L)
        // a fresh install: the newest Reading title here resumes at its first volume
        val first = fresh.copy(next = next)
        GlassTitles.hero(listOf(older, first, planned)) shouldBe Hero(first, resume = true)
    }

    @Test
    fun `build joins local volumes and keeps AniList progress`() {
        val e = listOf(entry(1, "CURRENT", volumes = 6).copy(progressVolumes = 4), entry(2, "PLANNING"))
        val built = GlassTitles.build(e, mapOf(1L to GlassTitles.Local(mangaId = 11, volumes = 6, read = 2, lastRead = 0)))
        built[0] shouldBe GlassTitle(e[0], localMangaId = 11, volumesHere = 6, volumesRead = 4, lastRead = null)
        built[1] shouldBe GlassTitle(e[1])
        built[0].readFraction shouldBe 4f / 6f
        built[1].readFraction shouldBe null
    }

    // Browse-style groups: 1 Action+Romance finished 6 vols, tags A(80) B(70); 2 Romance releasing 14 vols, tags A(90)
    // C(65); 3 Comedy releasing 3 vols, tag B(60) + spoiler S(95) + low-rank L(40); 4 Action, volumes unknown;
    // 5 Action 40 vols, finished, tag C(99)
    private fun AniListLibraryEntry.faceted(genres: List<String>, mediaStatus: String?, vararg tags: AniListLibraryTag) =
        copy(genres = genres, mediaStatus = mediaStatus, tags = tags.toList())

    private fun tag(name: String, rank: Int, spoiler: Boolean = false) = AniListLibraryTag(name, rank, spoiler)

    private val facets = listOf(
        list[0].copy(entry = list[0].entry.faceted(listOf("Action", "Romance"), "FINISHED", tag("A", 80), tag("B", 70))),
        list[1].copy(entry = list[1].entry.faceted(listOf("Romance"), "RELEASING", tag("A", 90), tag("C", 65))),
        list[2].copy(entry = list[2].entry.faceted(listOf("Comedy"), "RELEASING", tag("B", 60), tag("S", 95, spoiler = true), tag("L", 40))),
        list[3].copy(entry = list[3].entry.faceted(listOf("Action"), null)),
        list[4].copy(entry = list[4].entry.copy(volumes = 40).faceted(listOf("Action"), "FINISHED", tag("C", 99))),
    )

    private fun shown(f: TitleFilters, query: String = "") = ids(GlassTitles.filter(facets, query, f))

    @Test
    fun `genres need every selected one`() {
        shown(TitleFilters(genres = setOf("Action"))) shouldBe listOf(1L, 4L, 5L)
        shown(TitleFilters(genres = setOf("Action", "Romance"))) shouldBe listOf(1L)
        shown(TitleFilters(genres = setOf("Action")), query = "oshimai") shouldBe listOf(1L)
        TitleFilters(genres = setOf("Action")).toggleGenre("Action") shouldBe TitleFilters()
    }

    @Test
    fun `publishing status`() {
        shown(TitleFilters(published = "FINISHED")) shouldBe listOf(1L, 5L)
        shown(TitleFilters(published = "RELEASING")) shouldBe listOf(2L, 3L)
        val paused = facets.map { if (it.entry.mediaId == 2L) it.copy(entry = it.entry.copy(mediaStatus = "HIATUS")) else it }
        ids(GlassTitles.filter(paused, "", TitleFilters(published = "RELEASING"))) shouldBe listOf(2L, 3L)
    }

    @Test
    fun `length buckets, unknown volumes match none`() {
        shown(TitleFilters(length = Length.SHORT)) shouldBe listOf(3L) // 3 vols
        shown(TitleFilters(length = Length.MEDIUM)) shouldBe listOf(1L, 2L) // 6, 14
        shown(TitleFilters(length = Length.LONG)) shouldBe emptyList()
        shown(TitleFilters(length = Length.VERY_LONG)) shouldBe listOf(5L) // 40
        Length.entries.none { GlassTitles.inLength(null, it) } shouldBe true
        GlassTitles.inLength(5, Length.SHORT) shouldBe true
        GlassTitles.inLength(16, Length.LONG) shouldBe true
        GlassTitles.inLength(30, Length.LONG) shouldBe true
        GlassTitles.inLength(31, Length.VERY_LONG) shouldBe true
    }

    @Test
    fun `tags include, exclude and the three-tap cycle`() {
        shown(TitleFilters(tagsIn = setOf("A"))) shouldBe listOf(1L, 2L)
        shown(TitleFilters(tagsIn = setOf("A", "B"))) shouldBe listOf(1L)
        shown(TitleFilters(tagsOut = setOf("A"))) shouldBe listOf(3L, 4L, 5L)
        shown(TitleFilters(tagsIn = setOf("A"), tagsOut = setOf("C"))) shouldBe listOf(1L)
        val f = TitleFilters().cycleTag("A")
        f shouldBe TitleFilters(tagsIn = setOf("A"))
        f.cycleTag("A") shouldBe TitleFilters(tagsOut = setOf("A"))
        f.cycleTag("A").cycleTag("A") shouldBe TitleFilters()
    }

    @Test
    fun `spoiler and low-rank tags are never offered`() {
        val v = GlassTitles.view(facets, "", TitleFilters(), GlassSort.LAST_READ)
        v.tags.map { it.first }.toSet() shouldBe setOf("A", "B", "C")
        v.tags.first() shouldBe ("A" to 2) // ties broken A–Z
        GlassTitles.view(facets, "", TitleFilters(), GlassSort.LAST_READ, topTags = 1).tags shouldBe listOf("A" to 2)
        // a selected tag stays offered even when it falls out of the top list
        GlassTitles.view(facets, "", TitleFilters(tagsOut = setOf("C")), GlassSort.LAST_READ, topTags = 1).tags shouldBe
            listOf("C" to 2, "A" to 2)
    }

    @Test
    fun `faceted counts apply every other group`() {
        val f = TitleFilters(status = ListFilter.READING, genres = setOf("Action"), published = "FINISHED")
        val v = GlassTitles.view(facets, "", f, GlassSort.TITLE)
        ids(v.shown) shouldBe listOf(5L, 1L) // title sort: t5 before お兄ちゃん…
        // AniList counts ignore READING: Action + finished = 1, 5
        v.statusCounts[ListFilter.ALL] shouldBe 2
        v.statusCounts[ListFilter.READING] shouldBe 2
        v.statusCounts[ListFilter.COMPLETED] shouldBe 0
        // genre counts ignore Action: reading + finished = 1, 5; chips = the list's genres, Browse order
        v.genres shouldBe listOf("Action" to 2, "Comedy" to 0, "Romance" to 1)
        // status counts ignore FINISHED: reading + Action = 1, 5 (both finished), releasing none
        v.publishedCounts["FINISHED"] shouldBe 2
        v.publishedCounts["RELEASING"] shouldBe null
        v.lengthCounts shouldBe mapOf(Length.SHORT to 0, Length.MEDIUM to 1, Length.LONG to 0, Length.VERY_LONG to 1)
        v.hereCounts shouldBe mapOf(Here.EVERY to 1, Here.NOTHING to 1)
        // the count line = shown; Clear = the default filters show everything
        ids(GlassTitles.view(facets, "", TitleFilters(), GlassSort.TITLE).shown).size shouldBe 5
    }

    @Test
    fun `total from AniList, else the learned count, never below what is here`() {
        val releasing = GlassTitle(entry(7, "CURRENT"), localMangaId = 17, volumesHere = 4, volumesRead = 2)
        releasing.total shouldBe null // what is here is a floor, never a total
        releasing.copy(countSoFar = 12).total shouldBe 12
        releasing.copy(countSoFar = 3).total shouldBe 4
        releasing.copy(countSoFar = 12).readFraction shouldBe 2f / 12f
        GlassTitle(entry(8, "CURRENT", volumes = 6), countSoFar = 9).total shouldBe 6
    }

    @Test
    fun `learned counts feed every volume here and length`() {
        // title 4: 5 here, AniList count unknown
        GlassTitles.here(GlassTitles.withCounts(list, mapOf(4L to 5))[3]) shouldBe Here.EVERY
        GlassTitles.here(GlassTitles.withCounts(list, mapOf(4L to 8))[3]) shouldBe Here.SOME
        val learned = GlassTitles.withCounts(facets, mapOf(4L to 8))
        ids(GlassTitles.filter(learned, "", TitleFilters(length = Length.MEDIUM))) shouldBe listOf(1L, 2L, 4L)
        GlassTitles.view(learned, "", TitleFilters(), GlassSort.TITLE).lengthCounts[Length.MEDIUM] shouldBe 3
    }

    @Test
    fun `fill order - Reading, then here, then Plan to read`() {
        GlassTitles.fillOrder(list).map { it.mediaId } shouldBe listOf(4L) // only unknown AniList counts
        val unknown = list.map { it.copy(entry = it.entry.copy(volumes = null)) }
        GlassTitles.fillOrder(unknown).map { it.mediaId } shouldBe listOf(1L, 2L, 5L, 4L, 3L)
    }

    @Test
    fun `local volumes count only within 1 to total`() {
        // MASHLE: 18 volumes on AniList, 14 files here plus one read as "153" and one without a number
        val numbers = (1..14).map { it.toDouble() } + 153.0 + -1.0
        val e = listOf(entry(1, "CURRENT", volumes = 18))
        val built = GlassTitles.build(e, mapOf(1L to GlassTitles.Local(mangaId = 11, volumes = 16, read = 2, lastRead = 0, numbers = numbers)))
        built[0].volumesHere shouldBe 14
        GlassTitles.here(built[0]) shouldBe Here.SOME
        // total unknown: the raw count
        GlassTitles.build(listOf(entry(1, "CURRENT")), mapOf(1L to GlassTitles.Local(11, 16, 2, 0, numbers)))[0]
            .volumesHere shouldBe 16
        // a learned count (no AniList volumes) is the range too, and the floor uses the in-range count; volumes right
        // after a lagging count, in a row, still count
        val releasing = GlassTitles.build(listOf(entry(2, "CURRENT")), mapOf(2L to GlassTitles.Local(12, 16, 2, 0, numbers)))
        GlassTitles.withCounts(releasing, mapOf(2L to 18))[0].let { it.volumesHere shouldBe 14; it.total shouldBe 18 }
        GlassTitles.withCounts(releasing, mapOf(2L to 12))[0].let { it.volumesHere shouldBe 14; it.total shouldBe 14 }
        GlassTitles.volumesHere(numbers, 10) shouldBe 10
    }

    @Test
    fun `last read sort key is the read here, not an AniList refresh`() {
        // 1 read here at t=5 000 ms, its AniList entry refreshed later (updatedAt 9 s); 2 not here, updated at 6 s
        val e = listOf(entry(1, "CURRENT", volumes = 6, updatedAt = 9), entry(2, "CURRENT", volumes = 6, updatedAt = 6))
        val built = GlassTitles.build(e, mapOf(1L to GlassTitles.Local(mangaId = 11, volumes = 6, read = 2, lastRead = 5_000)))
        built[0].lastTouched shouldBe 5_000
        ids(GlassTitles.reading(built)) shouldBe listOf(2L, 1L)
        // a refreshed entry (new progress, same updatedAt) keeps the order
        val refreshed = GlassTitles.build(listOf(e[1], e[0].copy(progressVolumes = 3)), mapOf(1L to GlassTitles.Local(11, 6, 2, 5_000)))
        ids(GlassTitles.reading(refreshed)) shouldBe listOf(2L, 1L)
    }

    @Test
    fun `volume label`() {
        GlassTitles.volumeLabel(next) shouldBe "3"
        GlassTitles.volumeLabel(next.copy(number = 3.5)) shouldBe "3.5"
        GlassTitles.volumeLabel(next.copy(number = -1.0)) shouldBe "Vol. 03"
    }

    @Test
    fun `a paused series sits between the ones to read and the caught-up ones`() {
        val caught = GlassTitle(entry(6, "CURRENT", volumes = 3), 16, 3, 3, lastRead = 9_000)
        val open = GlassTitle(entry(1, "CURRENT", volumes = 6), 11, 6, 2, lastRead = 1_000)
        val held = GlassTitle(entry(2, "CURRENT", volumes = 6), 12, 6, 2, lastRead = 8_000)
        val paused = { t: GlassTitle -> t.localMangaId == 12L }
        ids(GlassTitles.reading(listOf(caught, held, open), paused = paused)) shouldBe listOf(1L, 2L, 6L)
        ids(GlassTitles.reading(listOf(caught, held, open), HomeSort.CATCH_UP, paused)) shouldBe listOf(1L, 2L, 6L)
    }

    @Test
    fun `home sorts - fewest to catch up, shortest, best rated`() {
        // left: 1 = 6 - 2 = 4, 2 = 14 - 9 = 5, 5 = 10 - 0 = 10; a caught-up one goes last
        val caught = GlassTitle(entry(6, "CURRENT", volumes = 3), 16, 3, 3, lastRead = 9_000)
        ids(GlassTitles.reading(list + caught, HomeSort.CATCH_UP)) shouldBe listOf(1L, 2L, 5L, 6L)
        val plans = listOf(
            GlassTitle(entry(7, "PLANNING", volumes = 12).copy(averageScore = 70)),
            GlassTitle(entry(8, "PLANNING", volumes = 2).copy(averageScore = 85)),
            GlassTitle(entry(9, "PLANNING", volumes = null)),
        )
        ids(GlassTitles.planning(plans, HomeSort.SHORTEST)) shouldBe listOf(8L, 7L, 9L)
        ids(GlassTitles.planning(plans, HomeSort.RATED)) shouldBe listOf(8L, 7L, 9L)
        HomeSort.of("nonsense", HomeSort.ADDED) shouldBe HomeSort.ADDED
    }

    @Test
    fun `a phone with no volumes orders Reading like the tablet from what the tablet shares`() {
        val tabletCaught = GlassTitle(entry(6, "CURRENT", volumes = 3, updatedAt = 5), 16, 3, 3, lastRead = 9_000)
        val tabletOpen = GlassTitle(entry(1, "CURRENT", volumes = 6, updatedAt = 9), 11, 6, 2, lastRead = 1_000)
        val phoneCaught = GlassTitle(entry(6, "CURRENT", volumes = 3, updatedAt = 5), volumesRead = 3, readElsewhere = 9_000, doneElsewhere = true)
        val phoneOpen = GlassTitle(entry(1, "CURRENT", volumes = 6, updatedAt = 9), volumesRead = 2, readElsewhere = 1_000)
        ids(GlassTitles.reading(listOf(tabletCaught, tabletOpen))) shouldBe listOf(1L, 6L)
        ids(GlassTitles.reading(listOf(phoneCaught, phoneOpen))) shouldBe listOf(1L, 6L)
        phoneOpen.lastTouched shouldBe 1_000L
        phoneOpen.copy(readElsewhere = null).lastTouched shouldBe 9_000L
    }

    @Test
    fun `an unread volume on the other device keeps a title out of waiting for a source`() {
        val phone = GlassTitle(entry(1, "CURRENT", volumes = 6), volumesRead = 4, cachedMax = 4)
        (GlassTitles.waitingFor(phone) != null) shouldBe true
        GlassTitles.waitingFor(phone.copy(unreadElsewhere = true)) shouldBe null
    }

    @Test
    fun `a releasing title the other device has more volumes of is not caught up on a phone`() {
        val phone = GlassTitle(entry(1, "CURRENT"), volumesRead = 3, countSoFar = 3)
        val other = GlassTitle(entry(2, "CURRENT", volumes = 5, updatedAt = 1), volumesRead = 3)
        ids(GlassTitles.reading(listOf(phone, other), HomeSort.CATCH_UP)) shouldBe listOf(2L, 1L)
        ids(GlassTitles.reading(listOf(phone.copy(totalElsewhere = 4), other), HomeSort.CATCH_UP)) shouldBe listOf(1L, 2L)
        phone.copy(countSoFar = null, totalElsewhere = 4).total shouldBe 4
        phone.copy(totalElsewhere = 2).total shouldBe 3
    }
}
