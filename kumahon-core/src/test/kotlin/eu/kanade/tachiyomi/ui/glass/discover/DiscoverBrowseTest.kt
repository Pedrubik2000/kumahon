package eu.kanade.tachiyomi.ui.glass.discover

import chimahon.anilist.AniListLibraryEntry
import chimahon.anilist.Length
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DiscoverBrowseTest {
    @Test
    fun `an empty filter asks for the popular titles, without adult ones unless allowed`() {
        val v = BrowseFilters().variables(1, adultAllowed = false)
        assertEquals(1, v["page"]!!.jsonPrimitive.content.toInt())
        assertEquals(listOf("POPULARITY_DESC"), v["sort"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("false", v["isAdult"]!!.jsonPrimitive.content)
        assertNull(BrowseFilters().variables(1, adultAllowed = true)["isAdult"])
    }

    @Test
    fun `genres, tags, status, length, search and my list become query variables`() {
        val f = BrowseFilters(
            search = " berserk ", genres = setOf("Action"), status = "FINISHED", length = Length.MEDIUM,
            myList = MyList.HIDE, tagsIn = setOf("Gore"), tagsOut = setOf("Harem"),
        )
        val v = f.variables(2, adultAllowed = true)
        assertEquals("berserk", v["search"]!!.jsonPrimitive.content)
        assertEquals(listOf("SEARCH_MATCH", "POPULARITY_DESC"), v["sort"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf("Action"), v["genres"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf("Gore"), v["tagIn"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf("Harem"), v["tagNotIn"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("FINISHED", v["status"]!!.jsonPrimitive.content)
        assertEquals("5", v["volGt"]!!.jsonPrimitive.content)
        assertEquals("16", v["volLt"]!!.jsonPrimitive.content)
        assertEquals("false", v["onList"]!!.jsonPrimitive.content)
        assertEquals("true", BrowseFilters(myList = MyList.ONLY_PLANNING).variables(1, true)["onList"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a tag cycles off, include, exclude, off`() {
        val a = BrowseFilters().cycleTag("Gore")
        assertEquals(setOf("Gore"), a.tagsIn)
        val b = a.cycleTag("Gore")
        assertEquals(setOf("Gore"), b.tagsOut)
        assertTrue(b.tagsIn.isEmpty())
        assertTrue(b.cycleTag("Gore").isEmpty)
    }

    private val page = """{"data":{"Page":{"pageInfo":{"hasNextPage":true},"media":[
        {"id":7,"title":{"native":"ベルセルク","romaji":"Berserk"},"coverImage":{"large":"l","extraLarge":"x"},"volumes":42,"status":"RELEASING","format":"MANGA",
         "genres":["Action"],"tags":[{"name":"Gore","rank":90,"isMediaSpoiler":false},{"name":"Twist","rank":70,"isMediaSpoiler":true}],
         "averageScore":93,"startDate":{"year":1989},"mediaListEntry":{"status":"PLANNING"}},
        {"id":8,"title":{"romaji":"Other"}}]},"Viewer":{"options":{"displayAdultContent":true}}}}"""

    @Test
    fun `a browse answer gives entries with the list status, the next page flag and the adult setting`() {
        val p = DiscoverParse.parseBrowse(page)
        assertTrue(p.hasNext)
        assertEquals(true, p.adultAllowed)
        assertEquals(listOf(7L, 8L), p.entries.map { it.mediaId })
        val e = p.entries[0]
        assertEquals("PLANNING", e.status)
        assertEquals("", p.entries[1].status)
        assertEquals("ベルセルク", e.native)
        assertEquals(42, e.volumes)
        assertEquals(1989, e.year)
        assertEquals(listOf("Gore" to false, "Twist" to true), e.tags.map { it.name to it.spoiler })
    }

    private fun pick(id: Long) = Pick(AniListLibraryEntry(mediaId = id, status = "PLANNING"), 0.0, 0.0, 50)

    @Test
    fun `this or that keeps one of two until a single title is left`() {
        var d = Duel.start((1L..5L).map(::pick))
        assertEquals(4, d.total)
        var rounds = 0
        while (d.winner == null) {
            assertTrue(d.pair != null)
            d = d.choose(first = true)
            rounds++
        }
        assertEquals(4, rounds)
        assertEquals(1L, d.winner!!.mediaId)
        assertEquals(setOf(2L, 3L, 4L, 5L), d.out)
        assertFalse(d.out.contains(1L))
    }

    @Test
    fun `a recommendation answer names the title it came from and the rating`() {
        val body = """{"data":{"Page":{"media":[{"id":1,"recommendations":{"nodes":[
            {"rating":12,"mediaRecommendation":{"id":9,"title":{"romaji":"R"},"countryOfOrigin":"JP","isAdult":false}},
            {"rating":null,"mediaRecommendation":null}]}}]},"Viewer":{"options":{"displayAdultContent":false}}}}"""
        val (pairs, adult) = DiscoverParse.parseRecs(body)
        assertEquals(false, adult)
        assertEquals(1, pairs.size)
        assertEquals(1L, pairs[0].from)
        assertEquals(9L, pairs[0].entry.mediaId)
        assertEquals(12, pairs[0].rating)
        assertEquals("JP", pairs[0].country)
    }

    @Test
    fun `Add to Plan to read writes only for a title that is on no list`() {
        assertTrue(PlanningRule.mayWrite(null))
        assertTrue(PlanningRule.mayWrite(""))
        assertFalse(PlanningRule.mayWrite("CURRENT"))
        assertFalse(PlanningRule.mayWrite("COMPLETED"))
        assertFalse(PlanningRule.mayWrite("PLANNING"))
        assertFalse(PlanningRule.mayWrite("DROPPED"))
    }

    @Test
    fun `the list status of one title is read from the answer, none when it is off the list`() {
        assertEquals("CURRENT", DiscoverParse.parseListStatus("""{"data":{"Media":{"id":1,"mediaListEntry":{"status":"CURRENT"}}}}"""))
        assertNull(DiscoverParse.parseListStatus("""{"data":{"Media":{"id":1,"mediaListEntry":null}}}"""))
    }

    @Test
    fun `a title's details give the entry and a plain description`() {
        val d = DiscoverParse.parseDetails(
            """{"data":{"Media":{"id":5,"title":{"romaji":"X"},"mediaListEntry":{"status":"COMPLETED"},
            "description":"A &quot;dark&quot; tale.<br><br>Second <i>part</i>."}}}""",
        )!!
        assertEquals(5L, d.entry.mediaId)
        assertEquals("COMPLETED", d.entry.status)
        assertEquals("A \"dark\" tale.\n\nSecond part.", d.description)
        assertNull(DiscoverParse.plain("  "))
    }

    @Test
    fun `the filter cache keeps the 20 most recently used sets`() {
        val c = SyncLru<Int, String>(3)
        (1..3).forEach { c.put(it, "v$it") }
        c.get(1)
        c.put(4, "v4")
        assertNull(c.get(2))
        assertEquals("v1", c.get(1))
        assertEquals(3, c.size)
    }
}
