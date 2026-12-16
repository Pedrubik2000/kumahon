package kumahon.desktop

import chimahon.volume.PageNames
import java.io.File

data class Series(val name: String, val volumes: List<File>)

fun libraryDir(data: File) = File(data, "library")

fun listLibrary(root: File): List<Series> =
    PageNames.order(root.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }) { it.name }
        .map { s -> Series(s.name, PageNames.order(s.listFiles().orEmpty().filter { isVolume(it) && !it.name.startsWith(".") }) { it.name }) }
        .filter { it.volumes.isNotEmpty() }

fun volumeLabel(f: File) = if (f.isDirectory) f.name else f.nameWithoutExtension

private fun isImage(f: File) = f.isFile && f.extension.lowercase() in PageNames.extensions + "jpeg"

private fun isVolumeFile(f: File) = f.isFile && f.extension.lowercase() in volumeExtensions

private fun hasImages(d: File) = d.listFiles().orEmpty().any(::isImage)

fun seriesGuess(files: List<File>): String {
    val f = files.firstOrNull() ?: return ""
    val n = f.nameWithoutExtension
        .replace(Regex("""[\[(（【][^\])）】]*[\])）】]"""), " ")
        .replace(Regex("""(?i)(\s*\b(vol(ume)?\.?|v)|\s*第)\s*\d+.*$"""), "")
        .replace(Regex("""[\s_-]*\d+\s*巻?\s*$"""), "")
        .trim(' ', '_', '-', '.')
    return n.ifEmpty { f.absoluteFile.parentFile?.name.orEmpty() }
}

fun planImport(picked: List<File>, root: File, filesSeries: String): List<Pair<File, File>> {
    val out = ArrayList<Pair<File, File>>()
    picked.filter { it.isDirectory }.forEach { d ->
        val kids = d.listFiles().orEmpty().filter { isVolumeFile(it) || (it.isDirectory && hasImages(it)) }
        when {
            kids.isNotEmpty() -> kids.forEach { out += it to File(File(root, d.name), it.name) }
            hasImages(d) -> out += d to File(File(root, d.name), d.name)
        }
    }
    val series = filesSeries.trim()
    if (series.isNotEmpty() && series.none { it in "\\/:*?\"<>|" } && !series.startsWith(".")) {
        picked.filter(::isVolumeFile).forEach { out += it to File(File(root, series), it.name) }
    }
    return out.distinctBy { it.second.path }
}

fun runImport(plan: List<Pair<File, File>>, root: File): Int {
    val tmp = File(root, ".importing").apply { deleteRecursively(); mkdirs() }
    var done = 0
    try {
        plan.forEachIndexed { i, (from, to) ->
            val part = File(tmp, "$i")
            from.copyRecursively(part)
            to.parentFile.mkdirs()
            if (part.renameTo(to)) done++ else part.deleteRecursively()
        }
    } finally {
        tmp.deleteRecursively()
    }
    return done
}
