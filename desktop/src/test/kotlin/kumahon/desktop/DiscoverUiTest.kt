package kumahon.desktop

import chimahon.anilist.AniListLibraryEntry
import chimahon.anilist.AniListLibraryTag
import eu.kanade.tachiyomi.ui.glass.discover.BrowseFilters
import eu.kanade.tachiyomi.ui.glass.discover.BrowseState
import eu.kanade.tachiyomi.ui.glass.discover.Reason
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DiscoverUiTest {
    @Test
    fun `each reason reads in the tablet's words`() {
        assertEquals("AniList readers of Berserk recommend it", reasonLine(Reason.Recommended("Berserk")))
        assertEquals("You tend to like Seinen, Dark", reasonLine(Reason.Taste(listOf("Seinen", "Dark"), emptyList())))
        assertEquals("Seinen: like Vagabond, Monster, which you completed", reasonLine(Reason.Taste(listOf("Seinen"), listOf("Vagabond", "Monster"))))
        assertEquals("Finished at 12 volumes: no waiting for the next one", reasonLine(Reason.Finished(12)))
        assertEquals("AniList readers score it 84%", reasonLine(Reason.Score(84)))
    }

    @Test
    fun `tag hints are the common unspoilt tags, the chosen ones first`() {
        fun e(id: Long, vararg t: AniListLibraryTag) = AniListLibraryEntry(mediaId = id, status = "", tags = t.toList())
        val b = BrowseState(
            BrowseFilters(), listOf(
                e(1, AniListLibraryTag("Gore", 90), AniListLibraryTag("Twist", 80, true), AniListLibraryTag("Low", 30)),
                e(2, AniListLibraryTag("Gore", 70), AniListLibraryTag("War", 65)),
            ),
        )
        assertEquals(listOf("Gore", "War"), tagHints(b, BrowseFilters()))
        assertEquals(listOf("Harem", "Gore", "War"), tagHints(b, BrowseFilters(tagsIn = setOf("Harem"))))
    }

    @Test
    fun `the count says plus while more pages wait`() {
        assertEquals("2+ titles", browseCount(BrowseState(BrowseFilters(), listOf(AniListLibraryEntry(mediaId = 1, status = ""), AniListLibraryEntry(mediaId = 2, status = "")), 1, true)))
        assertEquals("1 titles", browseCount(BrowseState(BrowseFilters(), listOf(AniListLibraryEntry(mediaId = 1, status = "")), 1, false)))
    }
}
