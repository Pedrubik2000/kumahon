package chimahon.anilist

import java.net.URLEncoder

class ChapterTalk(val reddit: String, val mangaDex: String) {
    companion object {
        fun of(english: String?, romaji: String?, chapter: Int): ChapterTalk? {
            if (chapter <= 0) return null
            val en = english?.trim().orEmpty()
            val ro = romaji?.trim().orEmpty()
            val series = en.ifEmpty { ro }
            if (series.isEmpty()) return null
            return ChapterTalk(
                "https://www.google.com/search?q=" + enc("site:reddit.com $series \"Chapter $chapter\""),
                "https://forums.mangadex.org/search/?q=" + enc("${ro.ifEmpty { en }} \"Ch. $chapter\"") + "&c%5Btitle_only%5D=1&o=relevance",
            )
        }

        private fun enc(text: String) = URLEncoder.encode(text, "UTF-8")
    }
}
