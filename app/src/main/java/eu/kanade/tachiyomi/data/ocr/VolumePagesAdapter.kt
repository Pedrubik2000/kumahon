package eu.kanade.tachiyomi.data.ocr

import android.content.Context
import chimahon.volume.PageNames
import chimahon.volume.VolumePages
import com.hippo.unifile.UniFile
import mihon.core.archive.archiveReader
import tachiyomi.core.common.util.system.ImageUtil

fun UniFile.volumePages(context: Context): VolumePages? = when {
    isDirectory -> DirectoryPages(this)
    name?.endsWith(".cbz") == true -> CbzPages(context, this)
    else -> null
}

fun UniFile.pageNames(context: Context): List<String>? = when {
    isDirectory -> listFiles()?.filter { it.isFile }?.mapNotNull { it.name }
    name?.endsWith(".cbz") == true -> archiveReader(context).use { r ->
        r.useEntries { all -> all.filter { it.isFile }.map { it.name }.toList() }
    }
    else -> null
}

class DirectoryPages(
    volumeDir: UniFile,
    sniff: (UniFile) -> Boolean = { f -> ImageUtil.findImageType { f.openInputStream() } != null },
) : VolumePages {
    private val files: List<UniFile> = PageNames.order(
        volumeDir.listFiles()
            ?.filter { it.isFile && it.name != null && (PageNames.hasImageName(it.name) || sniff(it)) }
            ?: emptyList(),
    ) { it.name.orEmpty() }

    override val count: Int = files.size

    override fun bytes(n: Int): ByteArray = files[n].openInputStream().use { it.readBytes() }

    override fun close() {}
}

class CbzPages(context: Context, cbz: UniFile) : VolumePages {
    private val archive = cbz.archiveReader(context)
    private val entries: List<String> = try {
        archive.useEntries { all ->
            PageNames.order(
                all
                    .filter { it.isFile && (PageNames.hasImageName(it.name) || ImageUtil.findImageType { archive.getInputStream(it.name)!! } != null) }
                    .map { it.name }
                    .toList(),
            ) { it }
        }
    } catch (e: Throwable) {
        archive.close()
        throw e
    }

    override val count: Int = entries.size

    override fun bytes(n: Int): ByteArray = archive.getInputStream(entries[n])!!.use { it.readBytes() }

    override fun close() {
        archive.close()
    }
}
