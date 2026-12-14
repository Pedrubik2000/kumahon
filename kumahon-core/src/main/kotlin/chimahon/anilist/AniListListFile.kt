package chimahon.anilist

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class SavedList(val refreshedAt: Long = 0, val entries: List<AniListLibraryEntry> = emptyList())

class AniListListFile(private val file: File) {
    fun load(): SavedList = runCatching { json.decodeFromString<SavedList>(file.readText()) }.getOrDefault(SavedList())

    fun save(refreshedAt: Long, list: List<AniListLibraryEntry>) = synchronized(lock) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json.encodeToString(SavedList(refreshedAt, list)))
        check(tmp.renameTo(file) || (file.delete() && tmp.renameTo(file))) { "Can't write ${file.name}" }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
        val lock = Any()
    }
}
