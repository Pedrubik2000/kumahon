package chimahon.anilist

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ChapterTalkTest {

    @Test
    fun `Reddit is a Google search on reddit for the English title and the exact chapter`() {
        ChapterTalk.of("Frieren: Beyond Journey's End", "Sousou no Frieren", 12)!!.reddit shouldBe
            "https://www.google.com/search?q=site%3Areddit.com+Frieren%3A+Beyond+Journey%27s+End+%22Chapter+12%22"
    }

    @Test
    fun `Reddit falls back to the romaji title`() {
        ChapterTalk.of(null, "Seitokai ni mo Ana wa Aru!", 3)!!.reddit shouldBe
            "https://www.google.com/search?q=site%3Areddit.com+Seitokai+ni+mo+Ana+wa+Aru%21+%22Chapter+3%22"
        ChapterTalk.of("  ", "Yani Neko", 1)!!.reddit shouldBe "https://www.google.com/search?q=site%3Areddit.com+Yani+Neko+%22Chapter+1%22"
    }

    @Test
    fun `MangaDex searches thread titles for the romaji title and the exact chapter`() {
        ChapterTalk.of("Frieren: Beyond Journey's End", "Sousou no Frieren", 12)!!.mangaDex shouldBe
            "https://forums.mangadex.org/search/?q=Sousou+no+Frieren+%22Ch.+12%22&c%5Btitle_only%5D=1&o=relevance"
        ChapterTalk.of("Only English", null, 7)!!.mangaDex shouldBe
            "https://forums.mangadex.org/search/?q=Only+English+%22Ch.+7%22&c%5Btitle_only%5D=1&o=relevance"
    }

    @Test
    fun `no chapter number or no title gives no links`() {
        ChapterTalk.of("Title", "Title", 0) shouldBe null
        ChapterTalk.of("Title", "Title", -1) shouldBe null
        ChapterTalk.of(null, " ", 4) shouldBe null
    }
}
