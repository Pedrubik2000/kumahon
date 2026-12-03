package eu.kanade.tachiyomi.util.storage

import android.app.Application
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.hippo.unifile.UniFile
import uy.kohesive.injekt.injectLazy

/**
 * A folder's children in ONE storage query. UniFile asks the provider again for each child's name, type and size
 * (and findFile lists the whole parent comparing names): 0.5-1 s for a 150-file folder on the Tab S7+.
 */
object TreeList {
    class Child(val name: String, val isDirectory: Boolean, val length: Long, val uri: Uri)

    private val context: Application by injectLazy()

    /** Null when [dir] is not a folder under a picked storage folder (plain files are fast anyway) or the query fails. */
    fun children(dir: UniFile): List<Child>? = runCatching { children(dir.uri) }.getOrNull()

    fun children(uri: Uri): List<Child>? {
        if (!DocumentsContract.isTreeUri(uri)) return null
        val id = if (DocumentsContract.isDocumentUri(context, uri)) DocumentsContract.getDocumentId(uri) else DocumentsContract.getTreeDocumentId(uri)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
        return context.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(uri, id), columns, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(Child(c.getString(1).orEmpty(), c.getString(2) == Document.MIME_TYPE_DIR, if (c.isNull(3)) 0 else c.getLong(3), DocumentsContract.buildDocumentUriUsingTree(uri, c.getString(0))))
                }
            }
        }
    }

    /**
     * The files of [name], a folder inside [base]: one query, the folder's id built as "parent id/name" (what
     * UniFile's findFile does). Null as [children], or when there is no such folder (the caller's slow path decides).
     */
    fun childrenOf(base: UniFile, name: String): List<Child>? = runCatching {
        val uri = base.uri
        if (!DocumentsContract.isTreeUri(uri)) return@runCatching null
        val parent = if (DocumentsContract.isDocumentUri(context, uri)) DocumentsContract.getDocumentId(uri) else DocumentsContract.getTreeDocumentId(uri)
        children(DocumentsContract.buildDocumentUriUsingTree(uri, "$parent/$name"))
    }.getOrNull()
}
