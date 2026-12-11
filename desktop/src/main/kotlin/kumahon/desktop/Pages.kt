package kumahon.desktop

import chimahon.volume.PageNames
import chimahon.volume.VolumePages
import java.io.File
import java.nio.charset.Charset
import java.nio.file.Files
import java.util.zip.ZipFile

class Pages(val names: List<String>, private val read: (Int) -> ByteArray, private val onClose: () -> Unit = {}) : VolumePages {
    override val count get() = names.size
    override fun bytes(n: Int) = read(n)
    override fun close() = onClose()
}

val volumeExtensions = setOf("cbz", "zip", "rar", "cbr")

fun isVolume(f: File) = f.isDirectory || f.extension.lowercase() in volumeExtensions

private const val HEAD = 32

fun openVolume(f: File, cache: File): Pages? = when {
    f.isDirectory -> folderPages(f)
    f.extension.lowercase() in setOf("cbz", "zip") -> zipPages(f)
    f.extension.lowercase() in setOf("rar", "cbr") -> rarPages(f, cache)
    else -> null
}

private fun folderPages(dir: File): Pages {
    val files = PageNames.order(
        dir.listFiles().orEmpty().filter { it.isFile && PageNames.isPage(it.name) { it.inputStream().use { s -> s.readNBytes(HEAD) } } },
    ) { it.name }
    return Pages(files.map { it.name }, { files[it].readBytes() })
}

private fun openZip(f: File): ZipFile = try {
    ZipFile(f)
} catch (e: Exception) {
    ZipFile(f, Charset.forName("MS932"))
}

private fun zipPages(f: File): Pages {
    val zip = openZip(f)
    return try {
        val entries = PageNames.order(
            zip.entries().asSequence().filter { e -> !e.isDirectory && PageNames.isPage(e.name) { zip.getInputStream(e).use { it.readNBytes(HEAD) } } }.toList(),
        ) { it.name }
        Pages(entries.map { it.name }, { n -> zip.getInputStream(entries[n]).use { it.readBytes() } }, zip::close)
    } catch (e: Throwable) {
        zip.close()
        throw e
    }
}

private fun rarPages(f: File, cache: File): Pages {
    cache.mkdirs()
    val dir = Files.createTempDirectory(cache.toPath(), "rar").toFile()
    try {
        val found = LibArchive.extract(f, dir)
        val pages = PageNames.order(found.filter { (name, file) -> PageNames.isPage(name) { file.inputStream().use { it.readNBytes(HEAD) } } }) { it.first }
        return Pages(pages.map { it.first }, { pages[it].second.readBytes() }, { dir.deleteRecursively() })
    } catch (e: Throwable) {
        dir.deleteRecursively()
        throw e
    }
}
