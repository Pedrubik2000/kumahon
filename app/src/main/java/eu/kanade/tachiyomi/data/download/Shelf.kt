package eu.kanade.tachiyomi.data.download

import eu.kanade.tachiyomi.data.download.RealDebridImportJob.Companion.BUNDLES
import eu.kanade.tachiyomi.data.download.RealDebridImportJob.Companion.CHAPTERS
import eu.kanade.tachiyomi.data.download.RealDebridImportJob.Companion.IMAGES
import eu.kanade.tachiyomi.data.download.RealDebridImportJob.Companion.imageHome
import eu.kanade.tachiyomi.data.download.RealDebridImportJob.Companion.loneVolumeName
import eu.kanade.tachiyomi.ui.browse.source.MangaImportUtil
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

internal class Shelf(
    val seriesTitle: String = "",
    private val japanese: Boolean = true,
    private val present: Set<Int> = emptySet(),
    private val lone: Int? = null,
) {
    sealed interface Spot {
        data class InFolder(val name: String) : Spot
        data class InChapter(val chapter: String, val name: String) : Spot
    }

    val originals = mutableListOf<String>()
    val written = mutableMapOf<Int, String>()
    val skipped = sortedSetOf<Int>()
    val held = mutableSetOf<Int>()
    var numberedSeen = 0
        private set
    private var loneSource: String? = null

    fun place(path: String, defaultChapter: String, inBundle: Boolean = false): Spot? {
        val parts = path.trim('/').split('/')
        val name = MangaImportUtil.getSafeFolderName(parts.last())
        val ext = name.substringAfterLast('.').lowercase()
        val isVolume = ext in CHAPTERS || (inBundle && ext in BUNDLES)
        return when {
            isVolume -> {
                originals += name
                val styled = MangaImportUtil.restyle(MangaImportUtil.volumeName(name), japanese)
                val volume = if (inBundle) styled else loneName(styled, name)
                if (alreadyHere(volume)) null else Spot.InFolder("$volume.$ext")
            }
            ext in BUNDLES -> Spot.InFolder(name)
            ext in IMAGES -> {
                val (original, prefix) = imageHome(listOf(defaultChapter) + parts.dropLast(1), seriesTitle)
                if (originals.lastOrNull() != original) originals += original
                val chapter = MangaImportUtil.getSafeFolderName(
                    loneName(MangaImportUtil.restyle(MangaImportUtil.volumeName(original), japanese), original),
                )
                if (alreadyHere(chapter)) null else Spot.InChapter(chapter, prefix + name)
            }
            else -> null
        }
    }

    fun hasNumber(name: String) = MangaImportUtil.volumeNumber(seriesTitle, name) != null

    private fun loneName(styled: String, source: String): String {
        val vol = lone ?: return styled
        if (loneSource != null && loneSource != source) return styled
        val named = loneVolumeName(styled, seriesTitle, vol, japanese)
        if (named != styled) loneSource = source
        return named
    }

    private fun alreadyHere(chapter: String): Boolean {
        val n = MangaImportUtil.volumeNumber(seriesTitle, chapter) ?: return false
        numberedSeen++
        held += n
        val skip = n in present || written[n].let { it != null && it != chapter }
        if (skip) {
            logcat(LogPriority.INFO) { "Real-Debrid: vol. $n already in $seriesTitle, $chapter skipped" }
            skipped += n
        } else {
            written[n] = chapter
        }
        return skip
    }
}
