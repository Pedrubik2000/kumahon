package mihon.feature.stats.sync

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kumahub.stats.ReadingSessions.Session
import org.junit.jupiter.api.Test
import tachiyomi.domain.immersion.model.ImmersionTitleIdentityAdapter
import tachiyomi.domain.immersion.repository.OwnReadingSession

class PeerReadingSessionsTest {

    private fun row(id: String, start: Long, end: Long = start + 60_000, chapter: String? = "42", library: Long? = 7) =
        OwnReadingSession(id, start, end, 50_000, 900, 6, "よつばと!", library, chapter)

    @Test
    fun `own rows become wire sessions with this device, volume and AniList id`() {
        val out = PeerReadingSessions.wire(
            "Galaxy Tab S7+",
            listOf(row("a", 1_000), row("b", 5_000, chapter = null, library = null)),
            { id -> if (id == "42") "第03巻" else "" },
            { id -> if (id == 7L) 104L else null },
        )
        out[0] shouldBe Session("Galaxy Tab S7+", 1_000, 61_000, 50_000, 900, 6, "よつばと!", "第03巻", 104)
        out[0].id shouldBe "Galaxy Tab S7+:1000"
        out[1].media shouldBe null
        out[1].volume shouldBe ""
    }

    @Test
    fun `two rows with the same start get distinct ids`() {
        val out = PeerReadingSessions.wire("tab", listOf(row("a", 1_000), row("b", 1_000), row("c", 1_001)), { "" }, { null })
        out.map { it.id } shouldBe listOf("tab:1000", "tab:1001", "tab:1002")
        out.all { it.end >= it.start } shouldBe true
    }

    @Test
    fun `a peer session keeps its id and numbers`() {
        val s = Session("pc", 2_000, 9_000, 6_000, 1_234, 9, "Yotsuba", "Vol 3", 104)
        val p = PeerReadingSessions.peer(s)
        p.key shouldBe "pc:2000"
        p.device shouldBe "pc"
        p.startedAt shouldBe 2_000
        p.endedAt shouldBe 9_000
        p.activeMs shouldBe 6_000
        p.characters shouldBe 1_234
        p.pages shouldBe 9
        p.volume shouldBe "Vol 3"
    }

    @Test
    fun `AniList id picks the library title, then the name, else one peer title per name`() {
        val library = PeerReadingSessions.Library(
            byAnilist = mapOf(104L to PeerReadingSessions.LibraryTitle(7, "よつばと!")),
            byName = mapOf("yotsuba" to PeerReadingSessions.LibraryTitle(8, "Yotsuba")),
        )
        val manga7 = ImmersionTitleIdentityAdapter.manga(7, "").id
        val manga8 = ImmersionTitleIdentityAdapter.manga(8, "").id
        val byMedia = PeerReadingSessions.titleOf(Session("pc", 1, 2, 1, 1, 1, "Other name", "", 104), library)
        byMedia.id shouldBe manga7
        byMedia.displayTitle shouldBe "よつばと!"
        PeerReadingSessions.titleOf(Session("pc", 1, 2, 1, 1, 1, "  YOTSUBA ", "", null), library).id shouldBe manga8
        val loose = PeerReadingSessions.titleOf(Session("pc", 1, 2, 1, 1, 1, "Dungeon Meshi", "", null), library)
        val again = PeerReadingSessions.titleOf(Session("pc", 9, 12, 1, 1, 1, "dungeon meshi", "", null), library)
        loose.id shouldBe again.id
        loose.id shouldNotBe manga7
        loose.displayTitle shouldBe "Dungeon Meshi"
        PeerReadingSessions.titleOf(Session("pc", 1, 2, 1, 1, 1, "A", "", 555), library).id shouldBe
            PeerReadingSessions.titleOf(Session("pc", 1, 2, 1, 1, 1, "B", "", 555), library).id
    }
}
