package kumahon.desktop

import chimahon.volume.PageNames
import java.io.File

class Series(val name: String, val volumes: List<File>)

fun libraryDir(data: File) = File(data, "library")

fun listLibrary(root: File): List<Series> =
    PageNames.order(root.listFiles().orEmpty().filter { it.isDirectory }) { it.name }
        .map { s -> Series(s.name, PageNames.order(s.listFiles().orEmpty().filter(::isVolume)) { it.name }) }
        .filter { it.volumes.isNotEmpty() }

fun volumeLabel(f: File) = if (f.isDirectory) f.name else f.nameWithoutExtension
