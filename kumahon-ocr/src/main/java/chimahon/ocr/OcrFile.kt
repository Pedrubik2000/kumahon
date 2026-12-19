package chimahon.ocr

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface OcrFileStorage {
    fun read(): String?
    fun write(text: String): Boolean
    fun delete()
}

@Serializable
data class OcrFileData(
    val pages: Map<Int, OcrPageData>,
    val version: Int = 2,
    val order: Int = 1,
)

class OcrFile(
    private val storage: OcrFileStorage,
    private val json: Json,
) {
    fun load(): OcrFileData? {
        val text = try {
            storage.read()
        } catch (e: Exception) {
            return null
        }
        if (text.isNullOrBlank()) return EMPTY
        return try {
            json.decodeFromString<OcrFileData>(text).let { data ->
                data.copy(pages = data.pages.filterValues { page -> page.engine !in OLD_HAYAI_ENGINES && page.blocks.none { it.splitsApart() } })
            }
        } catch (e: Exception) {
            null
        }
    }

    fun savePage(index: Int, page: OcrPageData, known: OcrFileData? = null): OcrFileData? {
        val base = known ?: load() ?: return null
        val updated = base.copy(pages = base.pages + (index to page))
        return if (storage.write(json.encodeToString(updated))) updated else null
    }

    fun stamp(data: OcrFileData): OcrFileData {
        val stamped = data.copy(order = PAGE_ORDER)
        return if (storage.write(json.encodeToString(stamped))) stamped else data
    }

    fun delete() = storage.delete()

    companion object {
        const val PAGE_ORDER = 2
        val EMPTY = OcrFileData(pages = emptyMap(), order = PAGE_ORDER)
    }
}
