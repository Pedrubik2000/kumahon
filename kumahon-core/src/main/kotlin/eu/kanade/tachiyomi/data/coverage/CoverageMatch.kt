package eu.kanade.tachiyomi.data.coverage

import eu.kanade.tachiyomi.data.download.FileSize
import eu.kanade.tachiyomi.source.online.all.PostFile
import eu.kanade.tachiyomi.source.online.all.VolumeLabels
import eu.kanade.tachiyomi.source.online.all.WpRawParser
import eu.kanade.tachiyomi.ui.browse.source.MangaImportUtil
import kotlinx.serialization.Serializable

@Serializable
data class Coverage(
    val sourceId: Long,
    val sourceName: String,
    val state: State,

    val postTitle: String? = null,
    val postUrl: String? = null,

    val volumes: Map<Int, String> = emptyMap(),

    val files: List<File> = emptyList(),

    val fetchedAt: Long = 0,

    val message: String? = null,
) {
    enum class State { FOUND, NOT_FOUND, NEEDS_VISIT, ERROR }

    @Serializable
    data class File(
        val volumes: List<Int>,
        val links: List<String>,

        val seeders: Int? = null,
        val size: String? = null,

        val scans: Boolean = false,
    )
}

object CoverageMatch {
    fun assemble(
        base: Coverage,
        titles: List<String>,
        postTitle: String,
        postUrl: String,
        perPost: List<List<PostFile>>,
        corrections: Map<String, Set<Int>>,
        dropped: (Int, PostFile) -> Unit = { _, _ -> },
    ): Coverage {
        val chapters = perPost.flatMapIndexed { i, all ->
            VolumeLabels.dropStrays(all, { matches(titles, it) }) { it.label }.also { kept -> (all - kept.toSet()).forEach { dropped(i, it) } }
        }.filter { it.links.isNotEmpty() }
        return base.copy(
            state = Coverage.State.FOUND,
            postTitle = postTitle,
            postUrl = postUrl,
            volumes = corrected(
                volumes(
                    chapters.map { it.label to it.links.first() },
                    last = chapters.filter { it.seeders == 0 }.map { it.links.first() }.toSet(),
                    sizes = chapters.mapNotNull { c -> FileSize.bytes(c.size)?.let { c.links.first() to it } }.toMap(),
                ),
                corrections,
            ),
            files = correctedFiles(files(chapters), corrections),
        )
    }

    private val tags = Regex("""[\[({【（][^\])}】）]*[\])}】）]""")
    private val inner = Regex("""[\[({【（]([^\])}】）]*)[\])}】）]""")

    fun matches(entryTitles: List<String>, postTitle: String): Boolean {
        val wanted = entryTitles.map { MangaImportUtil.seriesKey(it) }.filter { it.isNotEmpty() }.toSet()
        return keys(postTitle).any { it in wanted }
    }

    fun keys(postTitle: String): Set<String> {
        val base = WpRawParser.seriesTitle(postTitle)
        val readings = listOf(base, tags.replace(base, " ")) +
            inner.findAll(postTitle).map { WpRawParser.seriesTitle(it.groupValues[1]) }
        return readings.map { MangaImportUtil.seriesKey(it) }.filter { it.isNotEmpty() }.toSet()
    }

    fun volumes(chapters: List<Pair<String, String>>, last: Set<String> = emptySet(), sizes: Map<String, Long> = emptyMap()): Map<Int, String> {
        val result = sortedMapOf<Int, String>()
        chapters.map { (name, url) -> Triple(VolumeLabels.volumes(name), url, VolumeLabels.scans(name) || url in last) }
            .filter { it.first.isNotEmpty() }
            .sortedWith(compareBy<Triple<Set<Int>, String, Boolean>> { it.third }.thenBy { it.first.size }.thenByDescending { sizes[it.second] ?: 0L })
            .forEach { (vols, url) -> vols.forEach { result.putIfAbsent(it, url) } }
        return result
    }

    fun files(posts: List<PostFile>): List<Coverage.File> =
        posts.mapNotNull { p ->
            VolumeLabels.volumes(p.label).takeIf { it.isNotEmpty() && p.links.isNotEmpty() }
                ?.let { Coverage.File(it.sorted(), p.links, p.seeders, p.size, VolumeLabels.scans(p.label)) }
        }

    fun correctedFiles(files: List<Coverage.File>, corrections: Map<String, Set<Int>>): List<Coverage.File> =
        if (corrections.isEmpty()) {
            files
        } else {
            files.mapNotNull { f ->
                val held = f.links.firstNotNullOfOrNull { corrections[it] } ?: return@mapNotNull f
                f.copy(volumes = f.volumes.filter { it in held }).takeIf { it.volumes.isNotEmpty() }
            }
        }

    fun ordered(coverages: Collection<Coverage>, order: List<Long>): List<Coverage> =
        coverages.sortedBy { c -> order.indexOf(c.sourceId).let { if (it < 0) Int.MAX_VALUE else it } }

    fun links(volume: Int, inOrder: List<Coverage>): List<Pair<Long, String>> =
        inOrder.filter { it.state == Coverage.State.FOUND }
            .mapNotNull { c -> c.volumes[volume]?.let { l -> Triple(c.sourceId, l, c.files.any { (it.scans || it.seeders == 0) && l in it.links }) } }
            .distinctBy { it.second }
            .sortedBy { it.third }
            .map { it.first to it.second }

    fun firstSource(inOrder: List<Coverage>): Map<Int, Long> {
        val result = sortedMapOf<Int, Long>()
        inOrder.filter { it.state == Coverage.State.FOUND }
            .forEach { c -> c.volumes.keys.forEach { result.putIfAbsent(it, c.sourceId) } }
        return result
    }

    fun corrected(volumes: Map<Int, String>, corrections: Map<String, Set<Int>>): Map<Int, String> =
        if (corrections.isEmpty()) {
            volumes
        } else {
            volumes.filter { (v, link) -> corrections[link]?.contains(v) ?: true }.toSortedMap()
        }

    fun ranges(volumes: Collection<Int>): String {
        val sorted = volumes.toSortedSet().toList()
        if (sorted.isEmpty()) return ""
        val parts = mutableListOf<String>()
        var start = sorted[0]
        var prev = start
        (sorted.drop(1) + Int.MIN_VALUE).forEach { v ->
            if (v != prev + 1) {
                parts += if (start == prev) "$start" else "$start–$prev"
                start = v
            }
            prev = v
        }
        return parts.joinToString(", ")
    }
}
