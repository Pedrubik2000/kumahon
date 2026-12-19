package eu.kanade.tachiyomi.data.download

import android.app.Application
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.hippo.unifile.UniFile
import chimahon.nearby.FileNode
import chimahon.nearby.LendNode
import chimahon.nearby.NearbyDevices
import chimahon.nearby.NearbyRoutes
import chimahon.nearby.NearbyHost
import eu.kanade.tachiyomi.data.anilist.AniListLibrary
import eu.kanade.tachiyomi.ui.browse.source.MangaImportUtil
import kotlinx.coroutines.runBlocking
import tachiyomi.domain.storage.service.StorageManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.io.InputStream

internal object NearbyWiring {
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        NearbyHost.routes = { server ->
            NearbyRoutes.install(
                server,
                NearbyDevices.library(app, ::titleDir, MangaImportUtil::volumeNumber) { id -> Injekt.get<AniListLibrary>().get(id)?.titles.orEmpty() },
            )
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) = NearbyHost.start(app)

                override fun onStop(owner: LifecycleOwner) = NearbyHost.stop(app)
            },
        )
    }

    private fun titleDir(mediaId: Long): LendNode? = runBlocking {
        val local = Injekt.get<StorageManager>().getLocalSourceDirectory() ?: return@runBlocking null
        RealDebridImportJob.titleFolder(local, mediaId, Injekt.get<AniListLibrary>().get(mediaId)?.titles.orEmpty())?.let(::node)
    }

    private fun node(f: UniFile): LendNode? {
        val uri = f.uri
        if (uri.scheme == "file") return uri.path?.let { FileNode(File(it)) }
        return DocNode(Injekt.get<Application>().contentResolver, uri, DocumentsContract.getDocumentId(uri), f.name.orEmpty(), true, 0L, 0L)
    }

    private class DocNode(
        private val resolver: ContentResolver,
        private val tree: Uri,
        private val id: String,
        override val name: String,
        override val isDirectory: Boolean,
        override val length: Long,
        override val lastModified: Long,
    ) : LendNode {
        override fun children(): List<LendNode> {
            val cols = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
            return resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), cols, null, null, null)?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        add(DocNode(resolver, tree, c.getString(0), c.getString(1).orEmpty(), c.getString(2) == Document.MIME_TYPE_DIR, c.getLong(3), c.getLong(4)))
                    }
                }
            }.orEmpty()
        }

        override fun open(): InputStream =
            resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, id)) ?: throw java.io.FileNotFoundException(name)
    }
}
