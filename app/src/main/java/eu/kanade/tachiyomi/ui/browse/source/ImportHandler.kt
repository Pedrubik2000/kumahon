package eu.kanade.tachiyomi.ui.browse.source

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.source.local.LocalSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

object ImportHandler {

    suspend fun addMangaToLibrary(safeFolderName: String) =
        addMangaToLibrary(safeFolderName, Injekt.get(), Injekt.get())

    private suspend fun addMangaToLibrary(
        safeFolderName: String,
        mangaRepository: MangaRepository,
        libraryPreferences: LibraryPreferences,
    ) {
        val existingManga = mangaRepository.getMangaByUrlAndSourceId(safeFolderName, LocalSource.ID)
        val manga = if (existingManga == null) {
            val newManga = Manga.create().copy(
                url = safeFolderName,
                ogTitle = safeFolderName,
                source = LocalSource.ID,
                favorite = true,
                dateAdded = System.currentTimeMillis(),
            )
            val added = mangaRepository.insertNetworkManga(listOf(newManga))
            if (added.isNotEmpty()) added.first() else newManga
        } else {
            if (!existingManga.favorite) {
                mangaRepository.update(MangaUpdate(id = existingManga.id, favorite = true))
            }
            existingManga
        }

        if (existingManga == null) {
            val defaultCategoryId = libraryPreferences.defaultCategory().get()
            if (defaultCategoryId != -1) {
                mangaRepository.setMangaCategories(manga.id, listOf(defaultCategoryId.toLong()))
            }
        }
    }

    private fun getFileName(context: Context, uri: Uri): String? {
        return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            cursor.moveToFirst()
            cursor.getString(nameIndex)
        }
    }
}
