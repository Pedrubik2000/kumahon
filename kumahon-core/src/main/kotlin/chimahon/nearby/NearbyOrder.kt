package chimahon.nearby

import java.io.File
import java.util.zip.ZipFile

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

    fun partName(device: String, tag: String, anilist: Long, vol: Int): String =
        "$anilist-$vol-${(device + "|" + tag).hashCode().toUInt()}-${tag.take(16)}.part"

    fun readableZip(file: File): Boolean = runCatching {
        ZipFile(file).use { z ->
            val buf = ByteArray(4096)
            z.entries().asSequence().take(3).forEach { e -> if (!e.isDirectory) z.getInputStream(e).use { it.read(buf) } }
            true
        }
    }.getOrDefault(false)
}
