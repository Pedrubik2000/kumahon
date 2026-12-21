package eu.kanade.tachiyomi.data.download

import eu.kanade.tachiyomi.ui.browse.source.MangaImportUtil
import java.io.InputStream

object PackNames {
    val IMAGES = setOf("jpg", "jpeg", "png", "webp", "avif", "gif", "jxl", "heif")
    val CHAPTERS = setOf("cbz", "cbr", "cb7", "epub", "pdf")
    val BUNDLES = setOf("zip", "rar", "7z")

    fun loneVolumeName(styled: String, seriesTitle: String, wanted: Int, japanese: Boolean): String =
        if (MangaImportUtil.volumeNumber(seriesTitle, styled) != null) {
            styled
        } else {
            MangaImportUtil.restyle("Vol. %02d".format(wanted), japanese)
        }

    private val volumeRange = Regex("""\d\s*[-~〜～]\s*\d""")

    private val volumeMark = Regex(
        """第\s*\d+\s*巻|(?:^|[\s\-_])(?:v|vol\.?|volume)\s*\d+""",
        RegexOption.IGNORE_CASE,
    )

    private val coverFolders = setOf("表紙", "カバー", "cover", "covers")

    fun imageHome(folders: List<String>, seriesTitle: String): Pair<String, String> {
        val own = folders.last()
        val parent = folders.getOrNull(folders.size - 2)
        if (parent == null || own.any { it.isDigit() } || volumeRange.containsMatchIn(parent)) return own to ""
        val isVolume = volumeMark.findAll(parent).count() == 1 &&
            MangaImportUtil.volumeNumber(seriesTitle, MangaImportUtil.volumeName(parent)) != null
        if (!isVolume) return own to ""
        val first = if (own.trim().lowercase() in coverFolders) "000_" else ""
        return parent to first + MangaImportUtil.getSafeFolderName(own) + "_"
    }

    fun isBlank(data: InputStream): Boolean {
        repeat(64) {
            val b = data.read()
            if (b < 0) return true
            if (b != 0) return false
        }
        return true
    }

    fun blankReason(chapters: Collection<String>) = "${chapters.joinToString()} came out with empty pages twice: not added"

    fun missingVolumes(promised: Set<Int>, written: Set<Int>, skipped: Set<Int>, present: Set<Int>): Set<Int> =
        promised - written - skipped - present

    fun missingReason(
        missing: Set<Int>,
        sources: List<String>,
        dead: List<String> = emptyList(),
        local: Boolean = false,
    ): String {
        val verb = if (missing.size == 1) "was" else "were"
        val what = when {
            local -> if (missing.size == 1) "not in the file" else "not in the files"
            sources.isEmpty() && dead.isNotEmpty() -> "not found"
            else -> "not in the pack"
        }
        return "Vol. ${missing.sorted().joinToString()} $verb $what" +
            (if (sources.isEmpty()) "" else " (${sources.joinToString()})") +
            if (dead.isEmpty()) "" else "; dead link: ${dead.joinToString()}"
    }
}
