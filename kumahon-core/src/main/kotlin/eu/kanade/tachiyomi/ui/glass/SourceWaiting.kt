package eu.kanade.tachiyomi.ui.glass

/** Home "Fewest to catch up": a title whose next volume is out but in no source waits behind the readable ones. */
object SourceWaiting {
    /**
     * The volume the title waits for ([next], see [nextToRead]), or null when it is not waiting: it has volumes left ([left] > 0),
     * no unread volume is here ([unreadHere]: then it can be read now), the highest volume any fresh source coverage has is known
     * ([cachedMax]) and [next] is past it. No cache = null (readable, as before; a series found in no source is more likely a search
     * mismatch than a series in no source).
     */
    fun waitingFor(left: Int?, next: Int, unreadHere: Boolean, cachedMax: Int?): Int? {
        if (left == null || left <= 0 || unreadHere || cachedMax == null) return null
        return next.takeIf { it > cachedMax }
    }

    /**
     * The lowest volume (>= 1) not read. With the local volumes ([numbers], [readFlags] in the same order) a volume is read when it is a
     * read local volume or within the AniList [progress]; so 1, 2, 3, 5 read with 4 missing gives 4. Without them: [read] + 1.
     */
    fun nextToRead(numbers: List<Double>?, readFlags: List<Boolean>, progress: Int, read: Int): Int {
        if (numbers == null) return read + 1
        val done = numbers.indices.filter { readFlags.getOrElse(it) { false } }.map { numbers[it] }.toSet()
        return generateSequence(1) { it + 1 }.first { it > progress && it.toDouble() !in done }
    }

    /** Some volume here, past the [read] count, is not read ([numbers] and [readFlags] in the same order; a missing flag = unread). */
    fun hasUnreadHere(numbers: List<Double>, readFlags: List<Boolean>, read: Int): Boolean =
        numbers.indices.any { numbers[it] > read && !readFlags.getOrElse(it) { false } }
}
