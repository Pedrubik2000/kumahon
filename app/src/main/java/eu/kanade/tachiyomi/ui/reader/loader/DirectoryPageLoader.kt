package eu.kanade.tachiyomi.ui.reader.loader

import android.app.Application
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.util.lang.compareToCaseInsensitiveNaturalOrder
import tachiyomi.core.common.util.system.ImageUtil
import uy.kohesive.injekt.injectLazy
import java.io.InputStream

/**
 * Loader used to load a chapter from a directory given on [file].
 */
internal class DirectoryPageLoader(val file: UniFile) : PageLoader() {

    override var isLocal: Boolean = true

    private val context: Application by injectLazy()

    override suspend fun getPages(): List<ReaderPage> =
        (runCatching { treeFiles() }.getOrNull() ?: uniFiles())
            .filter { (name, open) -> ImageUtil.isImage(name, open) }
            .sortedWith { f1, f2 -> f1.first.compareToCaseInsensitiveNaturalOrder(f2.first) }
            .mapIndexed { i, (_, open) ->
                ReaderPage(i).apply {
                    stream = open
                    status = Page.State.Ready
                }
            }

    // the old way: 2-3 storage queries per file (name, is it a folder): 0.5-1 s for a 150-page volume on the tablet
    private fun uniFiles(): List<Pair<String, () -> InputStream>> = file.listFiles().orEmpty()
        .filter { !it.isDirectory }
        .map { f -> f.name.orEmpty() to { f.openInputStream() } }

    /** A folder under a picked storage folder: one query gives every child's name and type. Null for plain files. */
    private fun treeFiles(): List<Pair<String, () -> InputStream>>? {
        val uri = file.uri
        if (!DocumentsContract.isTreeUri(uri)) return null
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getDocumentId(uri))
        val resolver = context.contentResolver
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        return resolver.query(children, columns, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    if (c.getString(2) == Document.MIME_TYPE_DIR) continue
                    val doc = DocumentsContract.buildDocumentUriUsingTree(uri, c.getString(0))
                    add(c.getString(1).orEmpty() to { resolver.openInputStream(doc)!! })
                }
            }
        }
    }
}
