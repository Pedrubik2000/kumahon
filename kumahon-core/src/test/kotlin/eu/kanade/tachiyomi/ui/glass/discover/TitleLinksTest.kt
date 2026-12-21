package eu.kanade.tachiyomi.ui.glass.discover

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TitleLinksTest {

    private fun media(id: Int, type: String, format: String, title: String, adult: Boolean = false, list: String? = null) =
        """{"id":$id,"type":"$type","format":"$format","status":"FINISHED","title":{"native":"$title"},"coverImage":{"large":"c$id"},"isAdult":$adult""" +
            (if (list != null) ""","mediaListEntry":{"status":"$list"}""" else ""","mediaListEntry":null""") + "}"

    private val first = """{"data":{"Media":{"relations":{"edges":[
        {"relationType":"ADAPTATION","node":${media(1, "ANIME", "TV", "アニメ")}},
        {"relationType":"SIDE_STORY","node":${media(2, "MANGA", "NOVEL", "小説", list = "COMPLETED")}},
        {"relationType":"SEQUEL","node":${media(3, "MANGA", "MANGA", "続編")}},
        {"relationType":"OTHER","node":${media(4, "ANIME", "MUSIC", "歌")}},
        {"relationType":"SPIN_OFF","node":${media(5, "MANGA", "MANGA", "大人", adult = true)}},
        {"relationType":"PREQUEL","node":${media(6, "MANGA", "ONE_SHOT", "前日譚")}}
    ]},"staff":{"pageInfo":{"hasNextPage":true},"edges":[
        {"role":"Editing","node":{"id":10,"name":{"full":"Ed Itor","native":"編集"},"image":{"large":"https://s4.anilist.co/file/anilistcdn/staff/large/default.jpg"}}},
        {"role":"Story","node":{"id":11,"name":{"full":"Kanehito Yamada","native":"山田鐘人 "},"image":{"large":"p11"}}},
        {"role":"Translator (English)","node":{"id":12,"name":{"full":"Someone","native":null},"image":{"large":"p12"}}},
        {"role":"Touch-up Art & Lettering (English)","node":{"id":13,"name":{"full":"Letterer"},"image":{"large":"p13"}}},
        {"role":"Art","node":{"id":14,"name":{"native":"アベツカサ"},"image":{"large":"p14"}}}
    ]}},"Viewer":{"options":{"displayAdultContent":false}}}}"""

    private val second = """{"data":{"Media":{"staff":{"pageInfo":{"hasNextPage":false},"edges":[
        {"role":"Lettering (Portuguese)","node":{"id":12,"name":{"full":"Someone"},"image":{"large":"p12"}}}
    ]}}}}"""

    @Test
    fun `relations keep manga novels and anime, sequels and prequels first`() {
        val links = TitleLinksParse.page(null, first)
        assertEquals(listOf(3L, 6L, 1L, 2L), links.relations.map { it.entry.mediaId })
        assertEquals(listOf(LinkKind.MANGA, LinkKind.MANGA, LinkKind.ANIME, LinkKind.NOVEL), links.relations.map { it.kind })
        assertEquals("COMPLETED", links.relations.last().entry.status)
        assertEquals("", links.relations.first().entry.status)
    }

    @Test
    fun `adult titles stay out unless AniList shows them to him`() {
        assertFalse(TitleLinksParse.page(null, first).relations.any { it.entry.mediaId == 5L })
        val allowed = first.replace("\"displayAdultContent\":false", "\"displayAdultContent\":true")
        assertTrue(TitleLinksParse.page(null, allowed).relations.any { it.entry.mediaId == 5L })
    }

    @Test
    fun `story and art come first, a person with two roles is one portrait`() {
        val one = TitleLinksParse.page(null, first)
        assertEquals(listOf(11L, 14L, 10L, 12L, 13L), one.staff.map { it.id })
        assertEquals("山田鐘人", one.staff.first().name)
        assertNull(one.staff.first { it.id == 10L }.image)
        assertTrue(one.moreStaff)
        val two = TitleLinksParse.page(one, second)
        assertEquals(one.relations, two.relations)
        assertEquals(listOf("Translator (English)", "Lettering (Portuguese)"), two.staff.first { it.id == 12L }.roles)
        assertFalse(two.moreStaff)
        assertEquals(2, two.staffPage)
    }

    @Test
    fun `story and art roles`() {
        listOf("Story & Art", "Story & Art (vols 1-41)", "Story", "Art", "Original Creator", "Original Story", "Illustration")
            .forEach { assertTrue(TitleLinksParse.isStoryOrArt(it), it) }
        listOf("Touch-up Art & Lettering", "Assistant", "Art Assistant", "Original Character Design", "Editing")
            .forEach { assertFalse(TitleLinksParse.isStoryOrArt(it), it) }
    }

    @Test
    fun `a person's works go manga first then anime, page by page`() {
        fun works(roleA: String, more: Boolean) = """{"data":{"Staff":{"name":{"full":"Kanehito Yamada","native":"山田鐘人"},"image":{"large":"p"},"staffMedia":{"pageInfo":{"hasNextPage":$more},"edges":[
            {"staffRole":"$roleA","node":${media(1, "MANGA", "MANGA", "葬送のフリーレン")}}]}}}}"""
        var w = StaffWorks()
        w = TitleLinksParse.works(w, TitleLinksParse.MANGA, works("Story", true), false)
        assertEquals(TitleLinksParse.MANGA, w.nextType)
        assertEquals(2, w.nextPage)
        w = TitleLinksParse.works(w, TitleLinksParse.MANGA, works("Original Story", false), false)
        assertEquals("Story, Original Story", w.manga.single().label)
        assertEquals(TitleLinksParse.ANIME, w.nextType)
        assertEquals(1, w.nextPage)
        w = TitleLinksParse.works(w, TitleLinksParse.ANIME, """{"data":{"Staff":{"staffMedia":{"pageInfo":{"hasNextPage":false},"edges":[]}}}}""", false)
        assertNull(w.nextType)
        assertEquals("山田鐘人", w.name)
    }

    @Test
    fun `under a cover the relation, then his list status, else the series status`() {
        val r = TitleLinksParse.page(null, first).relations
        assertEquals("Sequel · Finished", TitleLinksText.line(r[0]))
        assertEquals("Side story · Completed", TitleLinksText.line(r[3]))
        assertEquals("Watching", TitleLinksText.listStatus("CURRENT", anime = true))
        assertEquals("Story · Finished", TitleLinksText.line(r[0].copy(label = "Story"), relation = false))
    }

    @Test
    fun `links to AniList and kumapie`() {
        assertEquals("https://anilist.co/anime/21", TitleLinksParse.aniListUrl(LinkKind.ANIME, 21))
        assertEquals("https://anilist.co/manga/96427", TitleLinksParse.aniListUrl(LinkKind.NOVEL, 96427))
        assertEquals("kumapie://anime/21", TitleLinksParse.kumapieLink(21))
        assertEquals("kumapie-debug://anime/21", TitleLinksParse.kumapieLink(21, debug = true))
    }
}
