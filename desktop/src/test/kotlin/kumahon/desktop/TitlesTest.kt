package kumahon.desktop

import chimahon.anilist.AniListLibraryEntry
import chimahon.anilist.Length
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class TitlesTest {
    private fun entry(id: Long, status: String = "CURRENT", read: Int = 0, volumes: Int? = null, genres: List<String> = emptyList(), native: String = "T$id") =
        AniListLibraryEntry(mediaId = id, status = status, progressVolumes = read, volumes = volumes, genres = genres, native = native)

    private fun series(name: String, vararg numbers: Int) = Series(name, numbers.map { File("$name/Vol. %02d.cbz".format(it)) })

    @Test fun linkedSeriesJoinsItsEntryAndTheRestStayOnThisPc() {
        val titles = Titles.build(listOf(entry(1), entry(2)), listOf(series("A", 1, 2), series("A copy", 1), series("Lone", 1)), mapOf("A" to 1L, "A copy" to 1L)) { null }
        assertEquals(listOf("al:1", "al:2", "dir:Lone"), titles.map { it.key })
        assertEquals(2, titles[0].here)
        assertNull(titles[1].series)
    }

    @Test fun foldersLinkedToTheSameTitleMergeAndKeepEveryFile() {
        val titles = Titles.build(listOf(entry(1, volumes = 3)), listOf(series("A", 1, 2), series("A extra", 2, 3)), mapOf("A" to 1L, "A extra" to 1L)) { null }
        assertEquals(1, titles.size)
        assertEquals(4, titles[0].series!!.volumes.size)
        assertEquals(listOf(true, true, true), titles[0].cells().map { it.file != null })
        assertEquals(listOf("A extra/Vol. 02.cbz"), titles[0].others().map { it.invariantSeparatorsPath })
    }

    @Test fun otherFilesAreWhatNoTileOpens() {
        val s = Series("A", listOf(File("A/Vol. 01.cbz"), File("A/Vol. 01 b.cbz"), File("A/Special.cbz")))
        val t = PcTitle(entry(1, volumes = 2), s, null)
        assertEquals(listOf("Vol. 01 b", "Special"), t.others().map { volumeLabel(it) })
    }

    @Test fun pluralsSayOneTitleOneVolume() {
        assertEquals("1 title", plural(1, "title"))
        assertEquals("0 volumes", plural(0, "volume"))
        assertEquals("2 titles", plural(2, "title"))
    }

    @Test fun cellsAreReadHereOrMissing() {
        val t = PcTitle(entry(1, read = 2, volumes = 5), series("A", 1, 3, 4), null)
        assertEquals(listOf(Tile.READ, Tile.READ, Tile.HERE, Tile.HERE, Tile.MISSING), t.cells().map { it.state })
        assertEquals(listOf(true, false, true, true, false), t.cells().map { it.file != null })
    }

    @Test fun cellsReachFilesPastTheAniListCount() {
        assertEquals(7, PcTitle(entry(1, volumes = 5), series("A", 7), null).cells().size)
        assertEquals(3, PcTitle(null, series("A", 1, 3), null).cells().size)
    }

    @Test fun cellsFollowSourcesOnlyWithoutAniListCount() {
        assertEquals(21, PcTitle(entry(1, volumes = 0), series("A", 1), null).cells(21).size)
        assertEquals(5, PcTitle(entry(1, volumes = 5), series("A", 1), null).cells(21).size)
    }

    @Test fun volumesHereIgnoresNumbersPastTheTotal() {
        assertEquals(2, PcTitle(entry(1, volumes = 3), series("A", 1, 2, 153), null).here)
    }

    @Test fun filters() {
        val a = PcTitle(entry(1, "CURRENT", genres = listOf("Action"), volumes = 4, native = "Berserk"), series("A", 1), null)
        val b = PcTitle(entry(2, "PLANNING", genres = listOf("Action", "Drama"), volumes = 20, native = "Other"), null, null)
        val c = PcTitle(null, series("Lone", 1), null)
        fun ids(f: Filters) = listOf(a, b, c).filter { Titles.matches(it, f) }.map { it.key }
        assertEquals(listOf("al:1", "al:2", "dir:Lone"), ids(Filters()))
        assertEquals(listOf("al:1"), ids(Filters(status = Shelf.READING)))
        assertEquals(listOf("al:1", "dir:Lone"), ids(Filters(pc = true)))
        assertEquals(listOf("al:2"), ids(Filters(genres = setOf("Action", "Drama"))))
        assertEquals(listOf("al:2"), ids(Filters(length = Length.LONG)))
        assertEquals(listOf("al:1"), ids(Filters(query = "berse")))
        assertEquals(listOf("dir:Lone"), ids(Filters(pc = true, query = "lone")))
    }

    @Test fun nextIsThePlaceThenTheFirstUnreadHere() {
        val s = series("A", 1, 2, 3)
        assertEquals(2, PcTitle(entry(1, read = 1, volumes = 3), s, Place(2.0, 5, 10)).next()?.number)
        assertEquals(2, PcTitle(entry(1, read = 1, volumes = 3), s, null).next()?.number)
        assertEquals(1, PcTitle(null, s, null).next()?.number)
        assertNull(PcTitle(entry(1), null, null).next())
    }

    @Test fun heroIsTheNewestPlaceOnThisPc() {
        val old = PcTitle(entry(1), series("A", 1), Place(1.0, 0, 5))
        val new = PcTitle(entry(2), series("B", 1), Place(1.0, 3, 9))
        assertEquals("al:2", Titles.hero(listOf(old, new, PcTitle(entry(3), series("C", 1), null)))?.key)
        assertEquals("al:3", Titles.hero(listOf(PcTitle(entry(3), series("C", 1), null)))?.key)
        assertNull(Titles.hero(emptyList()))
    }

    @Test fun heroSkipsPausedThenReadingThenPlanToRead() {
        val held = PcTitle(entry(1, read = 2, volumes = 9), series("A", 3), Place(3.0, 46, 99))
        val open = PcTitle(entry(2, volumes = 5), series("B", 1), Place(1.0, 3, 9))
        val nothingHere = PcTitle(entry(3, volumes = 5), null, null)
        val finished = PcTitle(entry(4, read = 3, volumes = 3), series("D", 3), Place(3.0, 90, 200))
        val long = PcTitle(entry(5, "PLANNING", volumes = 12), null, null)
        val short = PcTitle(entry(6, "PLANNING", volumes = 1), null, null)
        fun hero(vararg t: PcTitle, sort: Sort = Sort.ADDED) = Titles.hero(t.toList(), setOf(1L), Titles.planning(t.toList(), sort))?.key
        assertEquals("al:1", Titles.hero(listOf(held, open))?.key)
        assertEquals("al:2", hero(finished, held, nothingHere, open, long))
        assertEquals("al:3", hero(finished, held, nothingHere, long))
        assertEquals("al:5", hero(finished, held, long, short))
        assertEquals("al:6", hero(finished, held, long, short, sort = Sort.SHORTEST))
        assertNull(hero(held))
    }

    @Test fun fullyReadTitlesAreLastInBothOrders() {
        val done = PcTitle(entry(1, read = 3, volumes = 3), null, Place(3.0, 1, 900))
        val releasing = PcTitle(entry(2, read = 4), null, Place(4.0, 1, 800))
        val open = PcTitle(entry(3, read = 1, volumes = 5), null, Place(1.0, 1, 100))
        for (sort in Sort.READING) {
            assertEquals(listOf(3L, 1L, 2L), Titles.reading(listOf(done, releasing, open), sort, mapOf(2L to 4)).map { it.entry!!.mediaId })
        }
        assertEquals(listOf(2L, 3L, 1L), Titles.reading(listOf(done, releasing, open), Sort.RECENT).map { it.entry!!.mediaId })
    }

    @Test fun shelvesSort() {
        val a = PcTitle(entry(1, volumes = 10, read = 9), null, null)
        val b = PcTitle(entry(2, volumes = 5, read = 1), null, null)
        assertEquals(listOf(1L, 2L), Titles.reading(listOf(b, a), Sort.CATCH_UP).map { it.entry!!.mediaId })
        val p = PcTitle(entry(3, "PLANNING", volumes = 3), null, null)
        val q = PcTitle(entry(4, "PLANNING", volumes = 1), null, null)
        assertEquals(listOf(4L, 3L), Titles.planning(listOf(p, q), Sort.SHORTEST).map { it.entry!!.mediaId })
    }

    @Test fun linkingWritesLinksJsonThatPlacesReads(@TempDir dir: File) {
        val links = File(dir, "links.json")
        linkSeries(links, "Frieren", 12)
        linkSeries(links, "Other", 7)
        assertEquals(mapOf("Frieren" to 12L, "Other" to 7L), readLinks(links))
        assertEquals(12L, PlaceStore(File(dir, "places.json"), links).mediaId("Frieren"))
    }

    @Test fun placeStoreRemembersLastReadHere(@TempDir dir: File) {
        val store = PlaceStore(File(dir, "places.json"), File(dir, "links.json")) { 5_000_000_000_000L }
        assertNull(store.last("Frieren", emptyMap()))
        store.record("Frieren", "Vol. 03", 4, 100, null)
        assertEquals(3.0, store.last("Frieren", emptyMap())!!.volume, 0.0)
        assertEquals(4, store.last("Frieren", emptyMap())!!.page)
    }

    @Test fun coversAreFetchedOnceAndKeptOnDisk(@TempDir dir: File) {
        var calls = 0
        val c = CoverCache(dir, { calls++; byteArrayOf(1, 2, 3) })
        assertTrue(c.bytes("http://x/a.jpg")!!.contentEquals(byteArrayOf(1, 2, 3)))
        c.bytes("http://x/a.jpg")
        assertEquals(1, calls)
        assertNull(CoverCache(File(dir, "b"), { null }).bytes("http://x/b.jpg"))
        assertNull(CoverCache(File(dir, "c"), { error("offline") }).bytes("http://x/c.jpg"))
    }
}
