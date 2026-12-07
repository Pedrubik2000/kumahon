package eu.kanade.tachiyomi.ui.reader.viewer

import chimahon.DictionaryStyle
import chimahon.LookupResult
import eu.kanade.tachiyomi.ui.dictionary.TabInfo
import java.util.UUID

internal data class LookupFrame(
    val id: String = UUID.randomUUID().toString(),
    val query: String,
    val sentence: String,
    val sentenceOffset: Int,
    val results: List<LookupResult>,
    val styles: List<DictionaryStyle>,
    val mediaDataUris: Map<String, String>,
    val existingExpressions: Set<String>,
    val entryJsons: List<String>? = null,
)

internal data class LookupStack(
    val stack: List<LookupFrame> = emptyList(),
    val activeIndex: Int = 0,
) {
    val currentFrame: LookupFrame? get() = stack.getOrNull(activeIndex)

    fun buildTabs(): List<TabInfo> = stack.mapIndexed { i, frame ->
        TabInfo(label = frame.query.take(8) + if (frame.query.length > 8) "…" else "", active = i == activeIndex)
    }

    fun push(frame: LookupFrame): LookupStack {
        val kept = stack.take(activeIndex + 1) + frame
        return LookupStack(kept, kept.size - 1)
    }

    fun select(index: Int) = if (index in stack.indices) copy(activeIndex = index) else this

    fun back() = if (activeIndex > 0) copy(activeIndex = activeIndex - 1) else this

    fun patch(id: String, change: (LookupFrame) -> LookupFrame): LookupStack {
        val index = stack.indexOfFirst { it.id == id }
        if (index < 0) return this
        return copy(stack = stack.toMutableList().also { it[index] = change(it[index]) })
    }

    companion object {
        private val noise = Regex("[\\s\\p{Punct}「」『』【】（）〔〕［］｛｝〈〉《》…、。！？!?]+")

        fun cleanQuery(query: String) = query.replace(noise, "").trim()

        fun sentence(asked: String?, frame: LookupFrame?, fullText: String): String =
            asked?.takeIf { it.isNotBlank() } ?: frame?.sentence ?: fullText

        fun offset(asked: String?, offset: Int?, frame: LookupFrame?, fullText: String, charOffset: Int): Int {
            val target = sentence(asked, frame, fullText)
            return offset?.coerceIn(0, target.length)
                ?: frame?.sentenceOffset?.coerceIn(0, target.length)
                ?: charOffset.coerceIn(0, target.length)
        }
    }
}
