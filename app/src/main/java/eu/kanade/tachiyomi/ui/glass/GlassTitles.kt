package eu.kanade.tachiyomi.ui.glass

import chimahon.anilist.AniListLibraryEntry
import eu.kanade.tachiyomi.data.anilist.AniListLibrary
import eu.kanade.tachiyomi.ui.glass.discover.BrowseFilters
import eu.kanade.tachiyomi.ui.glass.discover.Length
import kumahub.anilist.AniListGenres

/** The next volume to read of a title on the tablet (a local-source chapter). */
data class NextVolume(val chapterId: Long, val name: String, val number: Double, val lastPageRead: Long)

/**
 * One AniList title as the glass screens show it: the list entry plus what is on the tablet (the local-source manga
 * bound to it by an AniList track row). [localMangaId] null = nothing local.
 */
data class GlassTitle(
    val entry: AniListLibraryEntry,
    val localMangaId: Long? = null,
    val volumesHere: Int = 0,
    /** max(local volumes read, AniList progressVolumes) */
    val volumesRead: Int = 0,
    /** epoch millis of the last read on the tablet */
    val lastRead: Long? = null,
    /** filled only for the hero candidate (see [GlassTitlesModel]) */
    val next: NextVolume? = null,
    /** volumes out so far learned from sources / MangaDex ([eu.kanade.tachiyomi.data.anilist.VolumeCounts]) */
    val countSoFar: Int? = null,
    /** the local chapters' numbers ([GlassTitles.volumesHere]); null = not read, [volumesHere] is the raw count */
    val localNumbers: List<Double>? = null,
    /** per local chapter (same order as [localNumbers]): read here? For "caught up", chapter by chapter */
    val localReadFlags: List<Boolean>? = null,
    /** the highest volume any cached source coverage has (any age); null = no cache for it ([SourceWaiting]) */
    val cachedMax: Int? = null,
    val readElsewhere: Long? = null,
    val doneElsewhere: Boolean = false,
    val unreadElsewhere: Boolean = false,
    val totalElsewhere: Int? = null,
    val chaptersOpen: Boolean = false,
    val chapterMode: Boolean = false,
    val chapter: eu.kanade.tachiyomi.ui.glass.title.ChapterResume? = null,
) {
    val mediaId: Long get() = entry.mediaId
    val name: String get() = entry.native ?: entry.romaji ?: entry.english ?: ""

    /**
     * AniList volumes, else the learned count so far (never below the volumes here); null = unknown. What is here is
     * a floor, never a total by itself.
     */
    val total: Int?
        get() = entry.volumes?.takeIf { it > 0 } ?: listOfNotNull(countSoFar?.takeIf { it > 0 }?.coerceAtLeast(volumesHere), totalElsewhere).maxOrNull()

    /** volumes read ÷ [total]; null when the volume count is unknown. */
    val readFraction: Float?
        get() = total?.let { (volumesRead.toFloat() / it).coerceIn(0f, 1f) }

    val lastTouched: Long get() = maxOf(lastRead ?: 0L, readElsewhere ?: 0L).takeIf { it > 0 } ?: (entry.updatedAt * 1000)
}

/** Library ANILIST row. */
enum class ListFilter(val statuses: Set<String>) {
    ALL(emptySet()),
    READING(setOf("CURRENT", "REPEATING")),
    PLANNING(setOf("PLANNING")),
    COMPLETED(setOf("COMPLETED")),
    PAUSED(setOf("PAUSED")),
    DROPPED(setOf("DROPPED")),
    ;

    fun matches(t: GlassTitle) = this == ALL || t.entry.status in statuses

    companion object {
        val more = listOf(COMPLETED, PAUSED, DROPPED)
    }
}

/** Library ON THIS TABLET row. */
enum class Here { EVERY, SOME, NOTHING }

enum class GlassSort { LAST_READ, TITLE, VOLUMES_HERE }

/** Home's row orders (Pedro, 2026-12-02); [key] is what the preference keeps. */
enum class HomeSort(val key: String) {
    RECENT("recent"), CATCH_UP("catch_up"), ADDED("added"), SHORTEST("shortest"), RATED("rated");

    companion object {
        val READING = listOf(RECENT, CATCH_UP)
        val PLANNING = listOf(ADDED, SHORTEST, RATED)
        fun of(key: String, default: HomeSort) = entries.firstOrNull { it.key == key } ?: default
    }
}

/**
 * The Library panel past search and sort. [published] = AniList MediaStatus (FINISHED / RELEASING). Genres and
 * included tags are "has every one", like Browse's AniList `genre_in` / `tag_in`.
 */
data class TitleFilters(
    val status: ListFilter = ListFilter.ALL,
    val here: Here? = null,
    val genres: Set<String> = emptySet(),
    val published: String? = null,
    val length: Length? = null,
    val tagsIn: Set<String> = emptySet(),
    val tagsOut: Set<String> = emptySet(),
) {
    /** Tag chip cycle: off → include → exclude → off (as [BrowseFilters.cycleTag]). */
    fun cycleTag(tag: String): TitleFilters = when (tag) {
        in tagsIn -> copy(tagsIn = tagsIn - tag, tagsOut = tagsOut + tag)
        in tagsOut -> copy(tagsOut = tagsOut - tag)
        else -> copy(tagsIn = tagsIn + tag)
    }

    fun toggleGenre(g: String) = copy(genres = if (g in genres) genres - g else genres + g)
}

/** A Library filter group; a group's counts apply every group but its own. */
enum class Facet { STATUS, HERE, GENRES, PUBLISHED, LENGTH, TAGS }

/** Everything the Library page shows; chip lists are in display order, name to count. */
data class LibraryView(
    val shown: List<GlassTitle> = emptyList(),
    val statusCounts: Map<ListFilter, Int> = emptyMap(),
    val hereCounts: Map<Here, Int> = emptyMap(),
    val genres: List<Pair<String, Int>> = emptyList(),
    val publishedCounts: Map<String?, Int> = emptyMap(),
    val lengthCounts: Map<Length, Int> = emptyMap(),
    val tags: List<Pair<String, Int>> = emptyList(),
)

/** The Home hero: [resume] = the reader can open [GlassTitle.next]; else only "Volumes". */
data class Hero(val title: GlassTitle, val resume: Boolean)

object GlassTitles {

    fun here(t: GlassTitle): Here {
        val total = t.total // for a releasing title: every volume out so far
        return when {
            t.volumesHere == 0 -> Here.NOTHING
            total != null && t.volumesHere >= total -> Here.EVERY
            else -> Here.SOME
        }
    }

    fun matchesQuery(t: GlassTitle, query: String): Boolean {
        val q = query.trim()
        return q.isEmpty() || t.entry.titles.any { it.contains(q, ignoreCase = true) }
    }

    fun filter(list: List<GlassTitle>, query: String, status: ListFilter, here: Here?): List<GlassTitle> =
        filter(list, query, TitleFilters(status = status, here = here))

    fun filter(list: List<GlassTitle>, query: String, f: TitleFilters): List<GlassTitle> =
        list.filter { matchesQuery(it, query) && matches(it, f) }

    /** The tags chips offer and filters use: rank 60+, not a spoiler (title page / Discover rule). */
    fun tagNames(t: GlassTitle): Set<String> =
        t.entry.tags.filter { it.rank >= 60 && !it.spoiler }.mapTo(HashSet()) { it.name }

    /** Browse's LENGTH ranges over AniList volumes (exclusive bounds); unknown volumes match no bucket. */
    fun inLength(volumes: Int?, l: Length): Boolean =
        l.contains(volumes)

    /** [skip] = leave that group out (its own counts). */
    fun matches(t: GlassTitle, f: TitleFilters, skip: Facet? = null): Boolean {
        val e = t.entry
        return (skip == Facet.STATUS || f.status.matches(t)) &&
            (skip == Facet.HERE || f.here == null || here(t) == f.here) &&
            (skip == Facet.GENRES || e.genres.containsAll(f.genres)) &&
            (skip == Facet.PUBLISHED || f.published == null || e.published == f.published) &&
            (skip == Facet.LENGTH || f.length == null || inLength(t.total, f.length)) &&
            (skip == Facet.TAGS || (f.tagsIn.isEmpty() && f.tagsOut.isEmpty()) ||
                tagNames(t).let { n -> n.containsAll(f.tagsIn) && f.tagsOut.none { it in n } })
    }

    /**
     * The Library page: [LibraryView.shown] = search + every group, sorted; each group's counts = search + every other
     * group. Genre chips = the list's genres (Browse's order first, the rest A–Z); tag chips = selected ones, then the
     * [topTags] most frequent of the rest.
     */
    fun view(all: List<GlassTitle>, query: String, f: TitleFilters, sort: GlassSort, topTags: Int = 12): LibraryView {
        val searched = all.filter { matchesQuery(it, query) }
        fun without(x: Facet) = searched.filter { matches(it, f, skip = x) }
        val genreCounts = without(Facet.GENRES).flatMap { it.entry.genres }.groupingBy { it }.eachCount()
        val genres = (all.flatMapTo(HashSet()) { it.entry.genres } + f.genres).sortedWith(
            compareBy<String> { AniListGenres.ALL.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } }.thenBy { it },
        )
        val tagCounts = without(Facet.TAGS).flatMap { tagNames(it) }.groupingBy { it }.eachCount()
        val chosen = f.tagsIn + f.tagsOut
        val top = tagCounts.entries.filter { it.key !in chosen }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(topTags)
        val byStatus = without(Facet.STATUS)
        val byLength = without(Facet.LENGTH)
        return LibraryView(
            shown = sort(searched.filter { matches(it, f) }, sort),
            statusCounts = ListFilter.entries.associateWith { s -> byStatus.count { s.matches(it) } },
            hereCounts = without(Facet.HERE).groupingBy { here(it) }.eachCount(),
            genres = genres.map { it to (genreCounts[it] ?: 0) },
            publishedCounts = without(Facet.PUBLISHED).groupingBy { it.entry.published }.eachCount(),
            lengthCounts = Length.entries.associateWith { l -> byLength.count { inLength(it.total, l) } },
            tags = chosen.map { it to (tagCounts[it] ?: 0) } + top.map { it.key to it.value },
        )
    }

    fun sort(list: List<GlassTitle>, sort: GlassSort): List<GlassTitle> = when (sort) {
        GlassSort.LAST_READ -> list.sortedByDescending { it.lastTouched }
        GlassSort.TITLE -> list.sortedBy { it.name }
        GlassSort.VOLUMES_HERE -> list.sortedWith(
            compareByDescending<GlassTitle> { it.volumesHere }.thenByDescending { it.lastTouched },
        )
    }

    /**
     * Order for the Home Reading shelf: series with something left to read first, last read first; then the caught-up ones
     * (nothing unread left), also last read first. A new volume gives a series an unread item again and it moves back up.
     */
    fun <T> List<T>.caughtUpLast(lastRead: (T) -> Long, unread: (T) -> Int): List<T> {
        val (open, done) = partition { unread(it) > 0 }
        return open.sortedByDescending(lastRead) + done.sortedByDescending(lastRead)
    }

    /** Volumes here not read yet; a title with nothing here has nothing to read (never "caught up": 1 stands for "not started"). */
    fun unreadHere(t: GlassTitle): Int {
        if (t.localMangaId == null || t.volumesHere == 0) return 1
        val numbers = t.localNumbers ?: return (t.volumesHere - t.volumesRead).coerceAtLeast(0)
        return unreadLocal(numbers, t.localReadFlags.orEmpty(), t.entry.progressVolumes)
    }

    /**
     * Local chapters still unread, chapter by chapter: one is read when it is read here ([readHere], same order as
     * [numbers]) or its number is within 1..[progress] (the AniList progress: read on paper, elsewhere). A file with no
     * number (-1), a duplicate edition or a number past the volume count each count by themselves.
     */
    fun unreadLocal(numbers: List<Double>, readHere: List<Boolean>, progress: Int): Int =
        chimahon.anilist.LocalVolumes.unread(numbers, readHere, progress)

    /** Every volume here is read. */
    fun isCaughtUp(t: GlassTitle) = t.localMangaId != null && t.volumesHere > 0 && unreadHere(t) == 0

    fun reading(list: List<GlassTitle>, sort: HomeSort = HomeSort.RECENT, paused: (GlassTitle) -> Boolean = { false }): List<GlassTitle> {
        val (hold, reading) = list.filter { ListFilter.READING.matches(it) }.partition(paused)
        val held = hold.sortedByDescending { it.lastTouched }
        if (sort != HomeSort.CATCH_UP) {
            val (finished, rest) = reading.partition { left(it) == 0 && !it.chaptersOpen }
            val (open, done) = rest.partition { it.chaptersOpen || (unreadHere(it) > 0 && !(it.volumesHere == 0 && it.doneElsewhere)) }
            return open.sortedByDescending { it.lastTouched } + held + done.sortedByDescending { it.lastTouched } + finished.sortedByDescending { it.lastTouched }
        }
        // fewest volumes left to the newest one out; unknown counts after them; caught up at the end
        val (open, done) = reading.partition { (left(it) ?: 1) > 0 }
        // the ones whose next volume is in no source come after the readable ones
        val (waiting, readable) = open.partition { waitingFor(it) != null }
        val byLeft = compareBy<GlassTitle> { left(it) ?: Int.MAX_VALUE }.thenByDescending { it.lastTouched }
        return readable.sortedWith(byLeft) + waiting.sortedWith(byLeft) + held + done.sortedByDescending { it.lastTouched }
    }

    fun planning(list: List<GlassTitle>, sort: HomeSort = HomeSort.ADDED): List<GlassTitle> {
        val planning = list.filter { ListFilter.PLANNING.matches(it) }
        return when (sort) {
            HomeSort.SHORTEST -> planning.sortedWith(compareBy<GlassTitle> { it.total ?: Int.MAX_VALUE }.thenByDescending { it.lastTouched })
            HomeSort.RATED -> planning.sortedWith(compareByDescending<GlassTitle> { it.entry.averageScore ?: -1 }.thenByDescending { it.lastTouched })
            else -> sort(planning, GlassSort.LAST_READ)
        }
    }

    /** The volume [t] waits for (read + 1) when it is out but in no source ([SourceWaiting]); null = readable or not known. */
    fun waitingFor(t: GlassTitle): Int? =
        SourceWaiting.waitingFor(
            left(t), SourceWaiting.nextToRead(t.localNumbers, t.localReadFlags.orEmpty(), t.entry.progressVolumes, t.volumesRead),
            // an unread volume here (past the read count) can be read now; without the file list, more here than read
            hasUnreadHere(t) || t.unreadElsewhere,
            t.cachedMax,
        )

    fun hasUnreadHere(t: GlassTitle): Boolean =
        t.localNumbers?.let { SourceWaiting.hasUnreadHere(it, t.localReadFlags.orEmpty(), t.volumesRead) } ?: (t.volumesHere > t.volumesRead)

    /** Volumes out ([GlassTitle.total]) not read yet; null when the count is unknown. */
    fun left(t: GlassTitle): Int? = t.total?.let { (it - t.volumesRead).coerceAtLeast(0) }

    fun hero(list: List<GlassTitle>, held: Set<Long> = emptySet(), planning: List<GlassTitle> = planning(list)): Hero? {
        heroes(list, held).firstOrNull()?.let { return Hero(it, resume = true) }
        val reading = list.filter { ListFilter.READING.matches(it) && it.mediaId !in held }.sortedByDescending { it.entry.updatedAt }
        val title = reading.firstOrNull { !isCaughtUp(it) && left(it) != 0 }
            ?: planning.firstOrNull { it.mediaId !in held }
            ?: reading.firstOrNull()
        return title?.let { Hero(it, resume = false) }
    }

    fun heroes(list: List<GlassTitle>, held: Set<Long> = emptySet()): List<GlassTitle> =
        list.filter { ((it.localMangaId != null && it.next != null) || it.chapter != null) && it.mediaId !in held }
            .sortedWith(compareByDescending<GlassTitle> { it.lastRead ?: 0L }.thenByDescending { it.entry.updatedAt })

    /**
     * Hero candidates in order: titles here with unread volumes left that were read here, latest first; then
     * (nothing read here yet, a fresh install) Reading titles here, most recently updated on AniList first.
     */
    fun heroCandidates(list: List<GlassTitle>, held: Set<Long> = emptySet(), unread: (GlassTitle) -> Boolean): List<GlassTitle> =
        list.filter { it.localMangaId != null && it.mediaId !in held && (it.lastRead != null || ListFilter.READING.matches(it)) && unread(it) }
            .sortedWith(compareByDescending<GlassTitle> { it.lastRead ?: 0L }.thenByDescending { it.entry.updatedAt })

    /**
     * Joins the AniList list with what is here: [linked] = mediaId → local manga (one per media, the one with the
     * most volumes). Local series without an AniList link are not shown.
     */
    fun build(entries: List<AniListLibraryEntry>, linked: Map<Long, Local>): List<GlassTitle> =
        entries.map { e ->
            val l = linked[e.mediaId]
            if (l == null) {
                GlassTitle(e, volumesRead = e.progressVolumes)
            } else {
                GlassTitle(
                    entry = e,
                    localMangaId = l.mangaId,
                    volumesHere = l.numbers?.let { volumesHere(it, e.volumes?.takeIf { v -> v > 0 }) } ?: l.volumes,
                    volumesRead = maxOf(l.read, e.progressVolumes),
                    lastRead = l.lastRead.takeIf { it > 0 },
                    localNumbers = l.numbers,
                    localReadFlags = l.numbers?.let { l.readFlags },
                )
            }
        }

    /**
     * Local chapters that count as volumes: numbers in 1..[total] when it is known, else all of them (a file read as
     * "153" in an 18-volume series is not a volume). A [learned] total (MangaDex / sources) can lag: the volumes right
     * after it, in a row, count too.
     */
    fun volumesHere(numbers: List<Double>, total: Int?, learned: Boolean = false): Int {
        return chimahon.anilist.LocalVolumes.here(numbers, total, learned)
    }

    /** [counts] = [eu.kanade.tachiyomi.data.anilist.VolumeCounts.counts]. */
    fun withCounts(list: List<GlassTitle>, counts: Map<Long, Int>, cached: Map<Long, Int> = emptyMap()): List<GlassTitle> =
        list.map { t ->
            val count = counts[t.mediaId]
            val numbers = t.localNumbers
            // no AniList volumes: the learned count is the range (AniList's was applied in build)
            val here = if (numbers != null && (t.entry.volumes ?: 0) <= 0 && count != null && count > 0) {
                volumesHere(numbers, count, learned = true)
            } else {
                t.volumesHere
            }
            t.copy(countSoFar = count, volumesHere = here, cachedMax = cached[t.mediaId])
        }

    /** Titles AniList gives no volume count for, in the order to ask: Reading, something here, Plan to read, rest. */
    fun fillOrder(list: List<GlassTitle>): List<AniListLibraryEntry> =
        list.filter { (it.entry.volumes ?: 0) <= 0 }
            .sortedBy {
                when {
                    ListFilter.READING.matches(it) -> 0
                    it.volumesHere > 0 -> 1
                    ListFilter.PLANNING.matches(it) -> 2
                    else -> 3
                }
            }
            .map { it.entry }

    /** A local-source manga as [build] needs it; [numbers] = its chapters' numbers (null: count [volumes] as is). */
    data class Local(val mangaId: Long, val volumes: Int, val read: Int, val lastRead: Long, val numbers: List<Double>? = null, val readFlags: List<Boolean> = emptyList())

    /** Volume label for the hero line: the number when the chapter has one ("3", "3.5"), else its name. */
    fun volumeLabel(next: NextVolume): String = when {
        next.number < 0 -> next.name
        next.number % 1.0 == 0.0 -> next.number.toLong().toString()
        else -> "%.1f".format(java.util.Locale.ROOT, next.number)
    }
}
