package chimahon.volume

import net.greypanther.natsort.CaseInsensitiveSimpleNaturalComparator
import java.io.File

interface VolumePages : AutoCloseable {
    val count: Int
    fun bytes(n: Int): ByteArray
}

object PageNames {
    private val extensions = setOf("avif", "gif", "heif", "jpg", "jxl", "png", "webp")
    private val natural = CaseInsensitiveSimpleNaturalComparator.getInstance<String>()

    fun hasImageName(name: String?): Boolean {
        if (name == null) return false
        if (File(name).extension.equals("cbi", ignoreCase = true)) return true
        return name.substringAfterLast('.') in extensions
    }

    fun <T> order(items: List<T>, name: (T) -> String): List<T> =
        items.sortedWith { a, b -> natural.compare(name(a), name(b)) }
}
