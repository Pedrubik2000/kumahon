package chimahon.reader

object PageBookmarkLogic {

    fun parse(text: String?): Set<Int> =
        text.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it > 0 }.toSortedSet()

    fun encode(pages: Set<Int>): String = pages.sorted().joinToString(",")

    fun toggle(pages: Set<Int>, shown: List<Int>): Pair<Set<Int>, Int?> {
        val hit = shown.filter { it in pages }
        return if (hit.isNotEmpty()) {
            (pages - hit.toSet()) to null
        } else {
            val first = shown.min()
            (pages + first) to first
        }
    }
}
