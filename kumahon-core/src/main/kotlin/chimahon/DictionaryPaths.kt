package chimahon

import java.io.File

data class DictionaryPaths(
    val termPaths: List<String> = emptyList(),
    val freqPaths: List<String> = emptyList(),
    val pitchPaths: List<String> = emptyList(),
    val kanjiPaths: List<String> = emptyList(),
)

object DictionaryLayout {
    val TYPES = listOf("term", "frequency", "pitch", "kanji")

    fun names(dictionariesDir: File): List<String> =
        TYPES.flatMap { type -> File(dictionariesDir, type).listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.map { it.name }.orEmpty() }.distinct()

    fun finalNames(all: List<String>, order: List<String>, enabled: Set<String>): List<String> {
        val ordered = order.filter { it in all } + all.filter { it !in order }
        return if (enabled.isEmpty()) ordered else ordered.filter { it in enabled }
    }

    fun paths(dictionariesDir: File, finalNames: List<String>): DictionaryPaths {
        fun of(type: String) = finalNames.map { File(File(dictionariesDir, type), it) }.filter { it.isDirectory }.map { it.absolutePath }
        return DictionaryPaths(of("term"), of("frequency"), of("pitch"), of("kanji"))
    }
}
