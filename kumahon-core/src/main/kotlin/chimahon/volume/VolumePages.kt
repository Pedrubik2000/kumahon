package chimahon.volume

import net.greypanther.natsort.CaseInsensitiveSimpleNaturalComparator
import java.io.File

interface VolumePages : AutoCloseable {
    val count: Int
    fun bytes(n: Int): ByteArray
}

object PageNames {
    val extensions = setOf("avif", "gif", "heif", "jpg", "jxl", "png", "webp")
    private val natural = CaseInsensitiveSimpleNaturalComparator.getInstance<String>()

    fun hasImageName(name: String?): Boolean {
        if (name == null) return false
        if (File(name).extension.equals("cbi", ignoreCase = true)) return true
        return name.substringAfterLast('.') in extensions
    }

    fun isPage(name: String?, head: () -> ByteArray): Boolean = hasImageName(name) || looksLikeImage(head())

    fun looksLikeImage(b: ByteArray): Boolean {
        fun at(i: Int, vararg v: Int) = b.size >= i + v.size && v.indices.all { b[i + it].toInt() and 0xFF == v[it] }
        fun text(i: Int, s: String) = at(i, *s.map { it.code }.toIntArray())
        return at(0, 0xFF, 0xD8, 0xFF) ||
            at(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) ||
            text(0, "GIF87a") || text(0, "GIF89a") ||
            (text(0, "RIFF") && text(8, "WEBP")) ||
            (text(4, "ftyp") && listOf("avif", "avis", "heic", "heix", "hevc", "hevx", "mif1", "msf1").any { text(8, it) }) ||
            at(0, 0xFF, 0x0A) || at(0, 0x00, 0x00, 0x00, 0x0C, 0x4A, 0x58, 0x4C, 0x20, 0x0D, 0x0A, 0x87, 0x0A)
    }

    fun isCover(name: String): Boolean =
        name.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
            .trimStart { !it.isLetterOrDigit() }.equals("cover", ignoreCase = true)

    fun compare(a: String, b: String): Int {
        val byCover = isCover(b).compareTo(isCover(a))
        return if (byCover != 0) byCover else natural.compare(a, b)
    }

    fun <T> order(items: List<T>, name: (T) -> String): List<T> =
        items.sortedWith { a, b -> compare(name(a), name(b)) }

    fun coverMovesFirst(names: List<String>): Boolean =
        names.any(::isCover) && order(names) { it } != names.sortedWith { a, b -> natural.compare(a, b) }
}
