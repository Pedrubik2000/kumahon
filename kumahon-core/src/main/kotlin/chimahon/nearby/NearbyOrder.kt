package chimahon.nearby

object NearbyOrder {
    const val NEARBY = -7001L
    const val NAME = "Nearby device"

    fun merge(order: List<Long>, ranked: List<Long>): List<Long> {
        val at = order.indexOf(NEARBY)
        val i = if (at < 0) 0 else ranked.count { order.indexOf(it) in 0 until at }
        return ranked.toMutableList().apply { add(i, NEARBY) }
    }

    fun triedFirst(order: List<Long>, off: Set<Long>, linkSource: Long): Boolean =
        NEARBY !in off && merge(order, listOf(linkSource)).first() == NEARBY

    fun resumeFrom(partLength: Long, size: Long): Long? = when {
        size <= 0 -> 0
        partLength == size -> null
        partLength in 1 until size -> partLength
        else -> 0
    }
}
