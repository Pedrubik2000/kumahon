package kumahon.desktop

import chimahon.volume.PageNames
import chimahon.volume.VolumePages
import java.io.File
import java.nio.charset.Charset
import java.nio.file.Files
import java.util.zip.ZipFile

class Pages(val names: List<String>, private val read: (Int) -> ByteArray, val damaged: String? = null, private val onClose: () -> Unit = {}, val source: File? = null) : VolumePages {
    private fun revision() = source?.let { f ->
        if (f.isDirectory) names.map { File(f, it).let { child -> child.length() to child.lastModified() } }
        else listOf(f.length() to f.lastModified())
    }
    private val opened = revision()
    fun unchanged() = opened == revision()
    override val count get() = names.size
    override fun bytes(n: Int) = read(n)
    override fun close() = onClose()
}

val volumeExtensions = setOf("cbz", "zip", "rar", "cbr")

fun isVolume(f: File) = f.isDirectory || f.extension.lowercase() in volumeExtensions

private const val HEAD = 32

fun openVolume(f: File, cache: File): Pages? = when {
    f.isDirectory -> folderPages(f)
    f.extension.lowercase() in setOf("cbz", "zip") -> firstThatOpens({ zipPages(f) }, { rarPages(f, cache) })
    f.extension.lowercase() in setOf("rar", "cbr") -> firstThatOpens({ rarPages(f, cache) }, { zipPages(f) })
    else -> null
}

private fun firstThatOpens(first: () -> Pages, second: () -> Pages): Pages = try {
    first()
} catch (e: Exception) {
    try {
        second()
    } catch (_: Exception) {
        throw e
    }
}

private fun folderPages(dir: File): Pages {
    val files = PageNames.order(
        dir.listFiles().orEmpty().filter { it.isFile && PageNames.isPage(it.name) { it.inputStream().use { s -> s.readNBytes(HEAD) } } },
    ) { it.name }
    return Pages(files.map { it.name }, { files[it].readBytes() }, source = dir)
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
        Pages(entries.map { it.name }, { n -> zip.getInputStream(entries[n]).use { it.readBytes() } }, onClose = zip::close, source = f)
    } catch (e: Throwable) {
        zip.close()
        throw e
    }
}

private fun rarPages(f: File, cache: File): Pages {
    cache.mkdirs()
    val dir = Files.createTempDirectory(cache.toPath(), "rar").toFile()
    try {
        val got = LibArchive.extract(f, dir) { name, head -> PageNames.isPage(name) { head } }
        val order = PageNames.order(got.files.indices.toList()) { got.files[it].first }
        val damaged = when {
            got.cut -> "cut short: ${order.size} pages"
            got.tooBig -> "too big: stopped at ${order.size} pages"
            got.failed.isNotEmpty() -> "damaged page ${order.indexOf(got.failed.first()) + 1}"
            else -> null
        }
        return Pages(order.map { got.files[it].first }, { got.files[order[it]].second.readBytes() }, damaged, { dir.deleteRecursively() }, f)
    } catch (e: Throwable) {
        dir.deleteRecursively()
        throw e
    }
}
