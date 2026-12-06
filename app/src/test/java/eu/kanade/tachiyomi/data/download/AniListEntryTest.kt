package eu.kanade.tachiyomi.data.download

import eu.kanade.tachiyomi.source.model.SManga
import io.kotest.matchers.shouldBe
import org.json.JSONObject
import org.junit.jupiter.api.Test

class AniListEntryTest {

    private val mashle = JSONObject(
        """
        {"id": 114960, "chapters": 162,
         "title": {"romaji": "Mashle", "native": "マッシュル-MASHLE-", "english": null},
         "description": "Mash Burnedead <i>has no magic</i>.<br>",
         "status": "FINISHED", "genres": ["Action", "Comedy"],
         "staff": {"edges": [
            {"role": "Story & Art", "node": {"name": {"full": "Hajime Koumoto"}}},
            {"role": "Translator", "node": {"name": {"full": "Someone"}}}]},
         "coverImage": {"extraLarge": "https://img.anili.st/cover.jpg"}}
        """,
    )

    @Test
    fun `an AniList answer becomes an entry`() {
        val e = AniListEntry.parse(mashle)
        e.id shouldBe 114960L
        e.chapters shouldBe 162L
        e.names shouldBe listOf("マッシュル-MASHLE-", "Mashle")
        e.english shouldBe null
        e.description shouldBe "Mash Burnedead has no magic."
        e.story shouldBe "Hajime Koumoto"
        e.art shouldBe "Hajime Koumoto"
        e.cover shouldBe "https://img.anili.st/cover.jpg"
    }

    @Test
    fun `the entry fills the series metadata`() {
        val m = AniListEntry.parse(mashle).toManga()
        m.title shouldBe "Mashle"
        m.author shouldBe "Hajime Koumoto"
        m.description shouldBe "マッシュル-MASHLE-\n\nMash Burnedead has no magic."
        m.genre shouldBe "Action, Comedy"
        m.status shouldBe SManga.COMPLETED
    }

    @Test
    fun `missing, null and blank fields are empty, never the text null`() {
        val e = AniListEntry.parse(JSONObject("""{"id": 7, "title": {"romaji": " ", "native": null}, "status": "HIATUS"}"""))
        e.names shouldBe emptyList()
        e.chapters shouldBe 0L
        e.genres shouldBe emptyList()
        e.story shouldBe null
        e.cover shouldBe null
        e.toManga().status shouldBe SManga.ON_HIATUS
        e.toManga().title shouldBe ""
    }
}
