package eu.kanade.tachiyomi.data.ocr

import chimahon.ocr.OcrFileStorage
import com.hippo.unifile.UniFile
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.File

private const val FOLDER_OCR_FILE = ".ocr_cache.json"
private const val ARCHIVE_OCR_SUFFIX = ".ocr.json"
private const val TMP_SUFFIX = ".tmp"

class SidecarOcrStorage(private val parent: UniFile?, private val name: String) : OcrFileStorage {

    override fun read(): String? =
        parent?.findFile(name)?.openInputStream()?.bufferedReader()?.use { it.readText() }

    override fun write(text: String): Boolean {
        val target = parent?.findFile(name) ?: parent?.createFile(name)
        if (target == null) {
            logcat(LogPriority.ERROR) { "OcrFile: failed to create $name" }
            return false
        }
        return atomicWrite(target, text)
    }

    override fun delete() {
        parent?.findFile(name)?.delete()
    }
}

class InternalOcrStorage(private val file: File) : OcrFileStorage {

    override fun read(): String? = if (file.exists()) file.readText() else null

    override fun write(text: String): Boolean = try {
        file.parentFile?.mkdirs()
        file.writeText(text)
        true
    } catch (e: Exception) {
        logcat(LogPriority.ERROR, e) { "OcrFile: failed to save to internal storage" }
        false
    }

    override fun delete() {
        file.delete()
    }
}

fun folderOcrStorage(dir: UniFile) = SidecarOcrStorage(dir, FOLDER_OCR_FILE)

fun archiveOcrStorage(archive: UniFile) = SidecarOcrStorage(archive.parentFile, "${archive.name}$ARCHIVE_OCR_SUFFIX")

fun volumeOcrStorage(volume: UniFile): OcrFileStorage? = when {
    volume.isDirectory -> folderOcrStorage(volume)
    volume.name?.endsWith(".cbz") == true -> archiveOcrStorage(volume)
    else -> null
}

private fun Any.atomicWrite(target: UniFile, text: String): Boolean {
    val tmp = target.parentFile?.createFile("${target.name}$TMP_SUFFIX")
        ?: run {
            logcat(LogPriority.ERROR) { "OcrFile: failed to create temp file for atomic write" }
            return false
        }
    try {
        tmp.openOutputStream().bufferedWriter().use {
            it.write(text)
            it.flush()
        }
        val targetName = target.name
        if (targetName == null) {
            tmp.delete()
            logcat(LogPriority.ERROR) { "OcrFile: target file has no name, aborting atomic write" }
            return false
        }
        target.delete()
        if (!tmp.renameTo(targetName)) {
            logcat(LogPriority.WARN) { "OcrFile: rename failed, trying fallback" }
            target.openOutputStream().bufferedWriter().use {
                it.write(text)
                it.flush()
            }
            tmp.delete()
        }
        return true
    } catch (e: Exception) {
        tmp.delete()
        logcat(LogPriority.ERROR, e) { "OcrFile: atomic write failed" }
        throw e
    }
}
