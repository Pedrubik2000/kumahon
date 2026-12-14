package eu.kanade.tachiyomi.data.coverage

import eu.kanade.tachiyomi.data.download.FileSize
import eu.kanade.tachiyomi.source.online.all.PostFile
import eu.kanade.tachiyomi.source.online.all.VolumeLabels
import eu.kanade.tachiyomi.source.online.all.WpRawParser
import eu.kanade.tachiyomi.ui.browse.source.MangaImportUtil
import kotlinx.serialization.Serializable

/** What one Real-Debrid source has of one AniList title. */
@Serializable
data class Coverage(
    val sourceId: Long,
    val sourceName: String,
    val state: State,
    /** The matched post (the first one when several match, as on Nyaa: one torrent per post). */
    val postTitle: String? = null,
    val postUrl: String? = null,
    /** Volume -> hoster link or magnet that holds it (a batch link covers several volumes). */
    val volumes: Map<Int, String> = emptyMap(),
    /**
     * Every archive whose name has a volume number, in the source's order, with all its links (packs and single
     * volumes, mirrors too). [volumes] is the one-link-per-volume pick from these that a Real-Debrid fetch uses.
     * Empty in a cache written before this field existed.
     */
    val files: List<File> = emptyList(),
    /** Epoch millis. */
    val fetchedAt: Long = 0,
    /** Why, for [State.NEEDS_VISIT] and [State.ERROR]. */
    val message: String? = null,
) {
    enum class State { FOUND, NOT_FOUND, NEEDS_VISIT, ERROR }

    /** One archive: the [volumes] its name says it holds; [links]: the source's preferred hoster first, then mirrors. */
    @Serializable
    data class File(
        val volumes: List<Int>,
        val links: List<String>,
        /** A torrent's: people sharing it when the source was read, and its size as the source writes it. */
        val seeders: Int? = null,
        val size: String? = null,
        /** Its name carries the "s" mark (scans): probably chapter folders, which are refused. */
        val scans: Boolean = false,
    )
}

/** Pure parts of source coverage, for tests. */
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

    /**
     * True when a post title is the entry's: one of its readings equals one of the entry's titles, ignoring case,
     * spaces and punctuation. Readings: the title without volume range / "raw" / trailing [alias]
     * ([WpRawParser.seriesTitle]), the same without [author] (tags), and each bracketed part (Excnn puts the
     * Japanese title in parentheses, Nyaa the romaji in brackets). Exact only: no match = not on this source.
     */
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

    /**
     * Volume -> link from (chapter name, url) pairs, newest first as sources list them. The link covering the fewest
     * volumes wins a volume (a single volume over a batch), then the first listed; a file with the "s" mark
     * ([VolumeLabels.scans]: chapter folders, refused by the import) or a link in [last] (a torrent nobody was
     * sharing when the source was read) only where nothing else has the volume. Of two equal files the bigger
     * ([sizes]: url -> bytes) is the better quality; an unknown size keeps the listed order.
     */
    fun volumes(chapters: List<Pair<String, String>>, last: Set<String> = emptySet(), sizes: Map<String, Long> = emptyMap()): Map<Int, String> {
        val result = sortedMapOf<Int, String>()
        chapters.map { (name, url) -> Triple(VolumeLabels.volumes(name), url, VolumeLabels.scans(name) || url in last) }
            .filter { it.first.isNotEmpty() }
            .sortedWith(compareBy<Triple<Set<Int>, String, Boolean>> { it.third }.thenBy { it.first.size }.thenByDescending { sizes[it.second] ?: 0L })
            .forEach { (vols, url) -> vols.forEach { result.putIfAbsent(it, url) } }
        return result
    }

    /** Every archive whose name has a volume number, in order: nothing is dropped for another. */
    fun files(posts: List<PostFile>): List<Coverage.File> =
        posts.mapNotNull { p ->
            VolumeLabels.volumes(p.label).takeIf { it.isNotEmpty() && p.links.isNotEmpty() }
                ?.let { Coverage.File(it.sorted(), p.links, p.seeders, p.size, VolumeLabels.scans(p.label)) }
        }

    /**
     * [files] without the volumes a corrected link did not hold (its mirrors are the same archive); a file left
     * with no volume goes.
     */
    fun correctedFiles(files: List<Coverage.File>, corrections: Map<String, Set<Int>>): List<Coverage.File> =
        if (corrections.isEmpty()) {
            files
        } else {
            files.mapNotNull { f ->
                val held = f.links.firstNotNullOfOrNull { corrections[it] } ?: return@mapNotNull f
                f.copy(volumes = f.volumes.filter { it in held }).takeIf { it.volumes.isNotEmpty() }
            }
        }

    /** [coverages] in [order] (source ids); sources not in it keep their place after. */
    fun ordered(coverages: Collection<Coverage>, order: List<Long>): List<Coverage> =
        coverages.sortedBy { c -> order.indexOf(c.sourceId).let { if (it < 0) Int.MAX_VALUE else it } }

    /**
     * (source id, link) for one volume, in source order, without the same link twice; links of a file with the
     * "s" mark ([Coverage.File.scans]) or of a torrent nobody was sharing (seeders 0 when the source was read)
     * after all others. First = the one to try.
     */
    fun links(volume: Int, inOrder: List<Coverage>): List<Pair<Long, String>> =
        inOrder.filter { it.state == Coverage.State.FOUND }
            .mapNotNull { c -> c.volumes[volume]?.let { l -> Triple(c.sourceId, l, c.files.any { (it.scans || it.seeders == 0) && l in it.links }) } }
            .distinctBy { it.second }
            .sortedBy { it.third } // stable: the source order stays inside each group
            .map { it.first to it.second }

    /** Volume -> the source that gives it first, given the order. */
    fun firstSource(inOrder: List<Coverage>): Map<Int, Long> {
        val result = sortedMapOf<Int, Long>()
        inOrder.filter { it.state == Coverage.State.FOUND }
            .forEach { c -> c.volumes.keys.forEach { result.putIfAbsent(it, c.sourceId) } }
        return result
    }

    /** [volumes] without those a corrected link did not hold ([corrections] = link -> the volumes it held). */
    fun corrected(volumes: Map<Int, String>, corrections: Map<String, Set<Int>>): Map<Int, String> =
        if (corrections.isEmpty()) {
            volumes
        } else {
            volumes.filter { (v, link) -> corrections[link]?.contains(v) ?: true }.toSortedMap()
        }

    /** "1–26, 28" */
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
