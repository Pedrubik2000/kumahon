package eu.kanade.tachiyomi.ui.browse.source

import chimahon.volume.ChapterRecognition
import kotlin.math.floor

object MangaImportUtil {
    private val unwanted = Regex("""(?:\b(?:v|ver|vol|version|volume|season|s|ch|chapter)[^a-z]?[0-9]+)|(?:\s+[0-9]+$)|(?:第?\s*[0-9]+\s*(?:巻|話|冊))""", RegexOption.IGNORE_CASE)

    private val illegalCharacters = Regex("""[\\/:*?"<>|]""")

    private val archiveExt = Regex("""\.(cbz|cbr|cb7|zip|rar|7z|epub|pdf)$""", RegexOption.IGNORE_CASE)
    private val tags = Regex("""[\[({【][^\])}】]*[\])}】]""")
    private val volumeMarker = Regex("""(?:^|[\s\-])(?:v|vol\.?|volume|tome|ch\.?|chapter|c)\s*\d.*$""", RegexOption.IGNORE_CASE)
    private val japaneseVolume = Regex("""\s*第?\s*\d+\s*[巻話冊].*$""")

    private val trailingNumbers = Regex("""[\s\-]+\d+[a-z]*\d*(?:\s*-\s*\d+[a-z]*\d*)?$""", RegexOption.IGNORE_CASE)

    fun seriesTitle(name: String): String {
        val bare = archiveExt.replace(name, "")
        var s = tags.replace(bare, " ").replace('_', ' ').replace(Regex("""\s+"""), " ")
            .trim(' ', '-', ',')
        val marked = volumeMarker.replace(s, "").let { japaneseVolume.replace(it, "") }
        if (marked != s) {
            s = marked
        } else {
            while (trailingNumbers.containsMatchIn(s)) s = trailingNumbers.replace(s, "")
        }
        return s.trim(' ', '-', '_', ',').ifBlank { bare.trim() }
    }

    private val jpVolume = Regex("""第?\s*(\d+)\s*巻\s*([a-z])?(?![a-z])""", RegexOption.IGNORE_CASE)
    private val volume = Regex("""(?:^|[\s\-_])(?:v|vol\.?|volume|tome)\s*(\d+)([a-z])?(?![a-z0-9])""", RegexOption.IGNORE_CASE)

    private val garbledJpVolume = Regex("""(?:æµ)?\s*(\d{1,3})\s*è¬""")
    private val chapters = Regex("""\d\s*話|(?:^|[\s\-_])(?:ch\.?|chapter|c)\s*\d""", RegexOption.IGNORE_CASE)
    private val lastNumber = Regex("""(?:^|[\s\-_])(\d{1,3})([a-z])?$""", RegexOption.IGNORE_CASE)

    private val bigTail = Regex("""[\s\-_]+\d{4,}$""")

    fun volumeName(name: String): String {
        val bare = tags.replace(archiveExt.replace(name, ""), " ").replace(Regex("""\s+"""), " ").trim()
        jpVolume.find(bare)?.let { m -> return label("第%02d巻", m) }
        garbledJpVolume.find(bare)?.let { m -> return "第%02d巻".format(m.groupValues[1].toInt()) }
        if (chapters.containsMatchIn(bare)) return bare
        (volume.find(bare) ?: lastNumber.find(bigTail.replace(bare, "")))?.let { m -> return label("Vol. %02d", m) }
        return bare.ifBlank { archiveExt.replace(name, "") }
    }

    private fun label(format: String, m: MatchResult): String {
        val letter = m.groupValues[2].lowercase()
        return format.format(m.groupValues[1].toInt()) + if (letter.isEmpty()) "" else " $letter"
    }

    fun volumeNumber(mangaTitle: String, name: String): Int? {
        val n = ChapterRecognition.parseChapterNumber(mangaTitle, archiveExt.replace(name, ""))
        return if (n < 0) null else floor(n).toInt()
    }

    fun volumeNumbers(mangaTitle: String, names: Collection<String>): Set<Int> =
        names.mapNotNullTo(mutableSetOf()) { volumeNumber(mangaTitle, it) }

    private val jpStyle = Regex("""^第\d+巻""")
    private val enStyle = Regex("""^Vol\. \d+""")
    private val styled = Regex("""^(?:第(\d+)巻|Vol\. (\d+))( [a-z])?$""")

    fun japaneseStyle(names: Collection<String>): Boolean =
        names.count { jpStyle.containsMatchIn(it) } >= names.count { enStyle.containsMatchIn(it) }

    fun restyle(volumeName: String, japanese: Boolean): String {
        val m = styled.matchEntire(volumeName) ?: return volumeName
        val n = m.groupValues[1].ifEmpty { m.groupValues[2] }.toInt()
        return (if (japanese) "第%02d巻" else "Vol. %02d").format(n) + m.groupValues[3]
    }

    fun chooseFolder(linked: List<String>, folders: List<String>, names: List<String>): String? {
        linked.firstOrNull { it in folders }?.let { return it }
        val keys = names.flatMap { listOf(it, seriesTitle(it)) }.map(::seriesKey).filter { it.isNotEmpty() }.toSet()
        return folders.firstOrNull { seriesKey(seriesTitle(it)) in keys || seriesKey(it) in keys }
    }

    const val JUNK_MAX_BYTES = 20L * 1024 * 1024

    fun isJunk(hasNumber: Boolean, packHasNumbered: Boolean, bytes: Long): Boolean =
        !hasNumber && packHasNumbered && bytes in 0 until JUNK_MAX_BYTES

    fun seriesKey(title: String) = title.lowercase().replace(Regex("""[^\p{L}\p{N}]"""), "")

    fun getSafeFolderName(title: String): String {
        return illegalCharacters.replace(title, "_").trim()
    }
}
