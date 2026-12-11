package chimahon.volume

import net.greypanther.natsort.CaseInsensitiveSimpleNaturalComparator
import java.io.File

interface VolumePages : AutoCloseable {
    val count: Int
    fun bytes(n: Int): ByteArray
}

object PageNames {
    val extensions = setOf("avif", "gif", "heif", "jpeg", "jpg", "jxl", "png", "webp")
    private val natural = CaseInsensitiveSimpleNaturalComparator.getInstance<String>()

    fun hasImageName(name: String?): Boolean {
        if (name == null) return false
        if (File(name).extension.equals("cbi", ignoreCase = true)) return true
        return name.substringAfterLast('.').lowercase() in extensions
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
