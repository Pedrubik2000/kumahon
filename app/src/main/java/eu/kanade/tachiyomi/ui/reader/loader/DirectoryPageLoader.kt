package eu.kanade.tachiyomi.ui.reader.loader

import android.app.Application
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.util.lang.compareToCaseInsensitiveNaturalOrder
import eu.kanade.tachiyomi.util.storage.TreeList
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

    /** A folder under a picked storage folder: one query (TreeList). Null for plain files. */
    private fun treeFiles(): List<Pair<String, () -> InputStream>>? = TreeList.children(file)
        ?.filter { !it.isDirectory }
        ?.map { c -> c.name to { context.contentResolver.openInputStream(c.uri)!! } }
}
