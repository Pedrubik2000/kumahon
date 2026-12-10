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
            json.decodeFromString<OcrFileData>(text)
        } catch (e: Exception) {
            null
        }
    }

    fun savePage(index: Int, page: OcrPageData, known: OcrFileData? = null): OcrFileData? {
        val base = known ?: load() ?: return null
        val updated = base.copy(pages = base.pages + (index to page))
        return if (storage.write(json.encodeToString(updated))) updated else null
    }

    fun delete() = storage.delete()

    companion object {
        val EMPTY = OcrFileData(pages = emptyMap())
    }
}
