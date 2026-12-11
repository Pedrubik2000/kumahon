package kumahon.desktop

import chimahon.volume.PageNames
import chimahon.volume.VolumePages
import com.github.junrar.Archive
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile

class Pages(val names: List<String>, private val read: (Int) -> ByteArray, private val onClose: () -> Unit = {}) : VolumePages {
    override val count get() = names.size
    override fun bytes(n: Int) = read(n)
    override fun close() = onClose()
}

val volumeExtensions = setOf("cbz", "zip", "rar", "cbr")

fun isVolume(f: File) = f.isDirectory || f.extension.lowercase() in volumeExtensions

private fun isPage(name: String) = name.lowercase().let { PageNames.hasImageName(it) || it.endsWith(".jpeg") }

fun openVolume(f: File): Pages? = when {
    f.isDirectory -> folderPages(f)
    f.extension.lowercase() in setOf("cbz", "zip") -> zipPages(f)
    f.extension.lowercase() in setOf("rar", "cbr") -> rarPages(f)
    else -> null
}

private fun folderPages(dir: File): Pages {
    val files = PageNames.order(dir.listFiles().orEmpty().filter { it.isFile && isPage(it.name) }) { it.name }
    return Pages(files.map { it.name }, { files[it].readBytes() })
}

private fun zipPages(f: File): Pages {
    val zip = ZipFile(f)
    return try {
        val entries = PageNames.order(zip.entries().asSequence().filter { !it.isDirectory && isPage(it.name) }.toList()) { it.name }
        Pages(entries.map { it.name }, { n -> zip.getInputStream(entries[n]).use { it.readBytes() } }, zip::close)
    } catch (e: Throwable) {
        zip.close()
        throw e
    }
}

private fun rarPages(f: File): Pages {
    val rar = Archive(f)
    return try {
        val headers = PageNames.order(rar.fileHeaders.filter { !it.isDirectory && isPage(it.fileName) }) { it.fileName }
        Pages(headers.map { it.fileName }, { n -> synchronized(rar) { ByteArrayOutputStream().also { rar.extractFile(headers[n], it) }.toByteArray() } }, rar::close)
    } catch (e: Throwable) {
        rar.close()
        throw e
    }
}
