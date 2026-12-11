package tachiyomi.domain.chapter.service

object ChapterRecognition {
    fun parseChapterNumber(mangaTitle: String, chapterName: String, chapterNumber: Double? = null): Double =
        chimahon.volume.ChapterRecognition.parseChapterNumber(mangaTitle, chapterName, chapterNumber)
}
