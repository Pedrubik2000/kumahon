package kumahon.desktop

import chimahon.anilist.AniListLibraryEntry
import chimahon.anilist.Length
import chimahon.anilist.LocalVolumes
import java.io.File

enum class Shelf(val label: String, val statuses: Set<String>) {
    ALL("All", emptySet()),
    READING("Reading", setOf("CURRENT", "REPEATING")),
    PLANNING("Plan to read", setOf("PLANNING")),
    COMPLETED("Completed", setOf("COMPLETED")),
    PAUSED("Paused", setOf("PAUSED")),
    DROPPED("Dropped", setOf("DROPPED")),
}

enum class Sort(val label: String) {
    RECENT("Most recent"), CATCH_UP("Fewest to catch up"), ADDED("Recently added"), SHORTEST("Shortest first"), RATED("Best rated");

    companion object {
        val READING = listOf(RECENT, CATCH_UP)
        val PLANNING = listOf(ADDED, SHORTEST, RATED)
    }
}

enum class Tile { READ, HERE, MISSING }

class Cell(val number: Int, val state: Tile, val file: File?)

class PcTitle(val entry: AniListLibraryEntry?, val series: Series?, val place: Place?) {
    val name: String = entry?.let { it.native ?: it.romaji ?: it.english }.orEmpty().ifEmpty { series?.name.orEmpty() }
    val key: String = entry?.let { "al:${it.mediaId}" } ?: "dir:${series?.name}"
    val numbers: List<Double> = series?.let { s -> s.volumes.map { volumeOf(s.name, volumeLabel(it)) } }.orEmpty()
    val total: Int? get() = entry?.volumes?.takeIf { it > 0 }
    val here: Int get() = if (series == null) 0 else LocalVolumes.here(numbers.distinct(), total)
    val read: Int get() = entry?.progressVolumes ?: 0
    val left: Int? get() = total?.let { (it - read).coerceAtLeast(0) }
    val unreadHere: Boolean get() = cells().any { it.state == Tile.HERE }
    val lastTouched: Long get() = place?.at ?: ((entry?.updatedAt ?: 0) * 1000)

    fun others(): List<File> {
        val tiled = cells().mapNotNullTo(HashSet()) { it.file }
        return series?.volumes?.filter { it !in tiled }.orEmpty()
    }

    fun cells(onSources: Int = 0): List<Cell> {
        val files = HashMap<Int, File>()
        series?.volumes?.forEachIndexed { i, f -> numbers[i].takeIf { it >= 1 && it % 1.0 == 0.0 }?.let { files.putIfAbsent(it.toInt(), f) } }
        val count = maxOf(total ?: onSources, files.keys.maxOrNull() ?: 0)
        return (1..count).map { n ->
            val f = files[n]
            Cell(n, if (n <= read) Tile.READ else if (f != null) Tile.HERE else Tile.MISSING, f)
        }
    }
}

class Filters(
    val status: Shelf = Shelf.ALL,
    val pc: Boolean = false,
    val genres: Set<String> = emptySet(),
    val length: Length? = null,
    val query: String = "",
)

fun plural(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"

object Titles {
    fun build(entries: List<AniListLibraryEntry>, series: List<Series>, links: Map<String, Long>, last: (String) -> Place?): List<PcTitle> {
        val inList = entries.mapTo(HashSet()) { it.mediaId }
        val (linked, free) = series.partition { links[it.name] in inList }
        val byId = linked.groupBy { links.getValue(it.name) }.mapValues { (_, l) ->
            val main = l.maxBy { it.volumes.size }
            Series(main.name, (listOf(main) + (l - main)).flatMap { it.volumes }.distinctBy { it.path })
        }
        return entries.map { e -> byId[e.mediaId].let { PcTitle(e, it, it?.let { s -> last(s.name) }) } } +
            free.map { PcTitle(null, it, last(it.name)) }
    }

    fun matches(t: PcTitle, f: Filters): Boolean {
        val e = t.entry
        if (f.query.isNotBlank() && (e?.titles ?: listOf(t.name)).none { it.contains(f.query.trim(), ignoreCase = true) }) return false
        if (f.pc && t.series == null) return false
        if (e == null) return f.status == Shelf.ALL && f.genres.isEmpty() && f.length == null
        return (f.status == Shelf.ALL || e.status in f.status.statuses) && e.genres.containsAll(f.genres) && (f.length == null || f.length.contains(t.total))
    }

    fun library(all: List<PcTitle>, f: Filters): List<PcTitle> =
        all.filter { matches(it, f) }.sortedByDescending { it.lastTouched }

    fun left(t: PcTitle, totals: Map<Long, Int>): Int? = t.left ?: totals[t.entry?.mediaId]?.let { (it - t.read).coerceAtLeast(0) }

    fun reading(all: List<PcTitle>, sort: Sort, totals: Map<Long, Int> = emptyMap()): List<PcTitle> {
        val (done, open) = all.filter { it.entry?.status in Shelf.READING.statuses }.sortedByDescending { it.lastTouched }.partition { left(it, totals) == 0 }
        return (if (sort == Sort.CATCH_UP) open.sortedBy { left(it, totals) ?: Int.MAX_VALUE } else open) + done
    }

    fun planning(all: List<PcTitle>, sort: Sort): List<PcTitle> {
        val list = all.filter { it.entry?.status in Shelf.PLANNING.statuses }
        return when (sort) {
            Sort.SHORTEST -> list.sortedWith(compareBy<PcTitle> { it.total ?: Int.MAX_VALUE }.thenByDescending { it.lastTouched })
            Sort.RATED -> list.sortedWith(compareByDescending<PcTitle> { it.entry?.averageScore ?: -1 }.thenByDescending { it.lastTouched })
            else -> list.sortedByDescending { it.lastTouched }
        }
    }

    fun hero(all: List<PcTitle>, held: Set<Long> = emptySet(), planning: List<PcTitle> = planning(all, Sort.ADDED), totals: Map<Long, Int> = emptyMap()): PcTitle? {
        val free = all.filter { it.entry?.mediaId !in held }
        val reading = free.filter { it.entry?.status in Shelf.READING.statuses }.sortedByDescending { it.entry!!.updatedAt }
        return free.filter { it.place != null && it.unreadHere }.maxByOrNull { it.place!!.at }
            ?: reading.firstOrNull { it.unreadHere }
            ?: reading.firstOrNull { it.series == null && left(it, totals) != 0 }
            ?: planning.firstOrNull { it.entry?.mediaId !in held }
            ?: reading.firstOrNull()
    }

    fun genres(all: List<PcTitle>): List<String> = all.flatMap { it.entry?.genres.orEmpty() }.groupingBy { it }.eachCount()
        .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key }
}

fun PcTitle.next(): Cell? {
    val all = cells()
    return place?.let { p -> all.firstOrNull { it.file != null && it.number.toDouble() == p.volume } }
        ?: all.firstOrNull { it.state == Tile.HERE }
        ?: all.firstOrNull { it.file != null }
}
