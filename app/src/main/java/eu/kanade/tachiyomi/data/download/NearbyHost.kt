package eu.kanade.tachiyomi.data.download

import android.content.Context
import chimahon.nearby.NearbyDevices
import chimahon.nearby.NearbyRoutes
import chimahon.srs.HubHost
import eu.kanade.tachiyomi.data.anilist.AniListLibrary
import eu.kanade.tachiyomi.ui.browse.source.MangaImportUtil
import kotlinx.coroutines.runBlocking
import tachiyomi.domain.storage.service.StorageManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

internal object NearbyHost {
    fun install(context: Context) {
        HubHost.routes = { server ->
            NearbyRoutes.install(
                server,
                NearbyDevices.library(context, ::titleDir, MangaImportUtil::volumeNumber) { id -> Injekt.get<AniListLibrary>().get(id)?.titles.orEmpty() },
            )
        }
    }

    private fun titleDir(mediaId: Long): File? = runBlocking {
        val local = Injekt.get<StorageManager>().getLocalSourceDirectory() ?: return@runBlocking null
        RealDebridImportJob.titleFolder(local, mediaId, Injekt.get<AniListLibrary>().get(mediaId)?.titles.orEmpty())?.filePath?.let(::File)
    }
}
