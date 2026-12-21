package eu.kanade.tachiyomi.data.download

import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.source.online.all.VolumeLabels
import eu.kanade.tachiyomi.ui.browse.source.MangaImportUtil
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.InputStream
import java.io.OutputStream

internal interface PackArchive {
    fun names(): List<String>
    fun entries(block: (name: String, data: InputStream) -> Unit): Boolean
}

internal class ChaptersException : Exception("It holds chapters, not volumes: nothing was added")

internal class PackWriter(private val checkCancelled: () -> Unit) {
    var shelf = Shelf()
    val created = mutableListOf<UniFile>()
    val blank = sortedSetOf<String>()
    private val partFiles = mutableListOf<Pair<UniFile, String>>()
    private val createdDirs = mutableListOf<UniFile>()

    fun target(
        mangaDir: UniFile,
        path: String,
        defaultChapter: String,
        inBundle: Boolean = false,
    ): Pair<UniFile, String>? = when (val spot = shelf.place(path, defaultChapter, inBundle)) {
        null -> null
        is Shelf.Spot.InFolder -> mangaDir to spot.name
        is Shelf.Spot.InChapter -> {
            val existed = mangaDir.findFile(spot.chapter) != null
            val dir = mangaDir.createDirectory(spot.chapter) ?: error("Can't create ${spot.chapter}")
            if (!existed) createdDirs += dir
            dir to spot.name
        }
    }

    fun save(dir: UniFile, name: String, write: (OutputStream) -> Unit): UniFile? {
        if (dir.findFile(name) != null) return null
        dir.findFile("$name.part")?.delete()
        partFiles += dir to "$name.part"
        val part = dir.createFile("$name.part") ?: error("Can't create $name")
        try {
            part.openOutputStream().use(write)
        } catch (e: Exception) {
            part.delete()
            throw e
        }
        if (!part.renameTo(name)) error("Can't rename $name")
        created += part
        return part
    }

    fun unpack(bundle: UniFile, mangaDir: UniFile, archive: PackArchive, volumesWanted: Boolean) {
        val stem = bundle.name.orEmpty().substringBeforeLast('.')
        if (volumesWanted) {
            val names = archive.names()
            if (VolumeLabels.areChapters(names)) {
                val folders = names.map { it.substringBeforeLast('/') }.distinct().take(12)
                logcat(LogPriority.WARN) { "Real-Debrid import: ${bundle.name} read as chapters: $folders" }
                bundle.delete()
                throw ChaptersException()
            }
        }
        val seenBefore = shelf.numberedSeen
        val unnumbered = mutableListOf<String>()
        val saved = mutableMapOf<String, MutableList<UniFile>>()
        val empty = sortedSetOf<String>()
        fun pass() = archive.entries { entry, data ->
            checkCancelled()
            val (dir, name) = target(mangaDir, entry, stem, inBundle = true) ?: return@entries
            val volumeFile = dir === mangaDir
            val hasNumber = shelf.hasNumber(name)
            val file = save(dir, name) { copyCancellable(data, it) } ?: return@entries
            val chapter = if (volumeFile) name.substringBeforeLast('.') else dir.name.orEmpty()
            if (file.openInputStream().use(PackNames::isBlank)) {
                empty += chapter
                created -= file
                file.delete()
                return@entries
            }
            saved.getOrPut(chapter) { mutableListOf() } += file
            if (volumeFile && !hasNumber) unnumbered += name
        }
        var truncated = pass()
        if (empty.isNotEmpty()) {
            logcat(LogPriority.WARN) { "Real-Debrid import: ${bundle.name} gave empty pages in $empty, unpacking again" }
            empty.clear()
            truncated = pass()
        }
        empty.forEach { chapter ->
            logcat(LogPriority.WARN) { "Real-Debrid import: $chapter still has empty pages, not kept" }
            saved[chapter].orEmpty().forEach { created -= it; it.delete() }
            createdDirs.filter { it.name == chapter && it.exists() && it.listFiles().isNullOrEmpty() }.forEach { it.delete() }
            shelf.drop(chapter)
        }
        blank += empty
        if (truncated) logcat(LogPriority.WARN) { "Real-Debrid import: ${bundle.name} is cut short; kept what it has" }
        val numbered = shelf.numberedSeen > seenBefore
        unnumbered.forEach { name ->
            val file = mangaDir.findFile(name) ?: return@forEach
            if (MangaImportUtil.isJunk(hasNumber = false, packHasNumbered = numbered, bytes = file.length())) {
                logcat(LogPriority.INFO) { "Real-Debrid: $name (${file.length()} B) is no volume, not kept" }
                file.delete()
            }
        }
        bundle.delete()
    }

    fun deleteParts() {
        partFiles.forEach { (dir, name) -> runCatching { dir.findFile(name)?.delete() } }
    }

    fun undo(createdSeries: UniFile?) {
        deleteParts()
        created.asReversed().forEach { runCatching { if (it.exists()) it.delete() } }
        (createdDirs.asReversed() + listOfNotNull(createdSeries)).forEach { dir ->
            runCatching { if (dir.exists() && dir.listFiles().isNullOrEmpty()) dir.delete() }
        }
    }

    private fun copyCancellable(input: InputStream, out: OutputStream) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var sinceCheck = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            sinceCheck += n
            if (sinceCheck >= 1L shl 20) {
                sinceCheck = 0
                checkCancelled()
            }
        }
    }
}
