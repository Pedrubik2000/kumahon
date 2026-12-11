package kumahon.desktop

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.PointerByReference
import java.io.File

interface ArchiveApi : Library {
    fun archive_read_new(): Pointer
    fun archive_read_support_format_rar(a: Pointer): Int
    fun archive_read_support_format_rar5(a: Pointer): Int
    fun archive_read_support_format_zip(a: Pointer): Int
    fun archive_read_set_options(a: Pointer, options: String): Int
    fun archive_read_open_filename_w(a: Pointer, name: WString, block: Long): Int
    fun archive_read_next_header(a: Pointer, entry: PointerByReference): Int
    fun archive_entry_filetype(e: Pointer): Int
    fun archive_entry_pathname_utf8(e: Pointer): Pointer?
    fun archive_entry_pathname(e: Pointer): Pointer?
    fun archive_read_data(a: Pointer, buf: ByteArray, size: Long): Long
    fun archive_read_data_skip(a: Pointer): Int
    fun archive_error_string(a: Pointer): String?
    fun archive_read_free(a: Pointer): Int
}

class Extracted(val files: List<Pair<String, File>>, val cut: Boolean, val tooBig: Boolean, val failed: List<Int>)

object LibArchive {
    var home: File = File(System.getProperty("java.io.tmpdir"), "kumahon")

    private const val OK = 0
    private const val EOF = 1
    private const val WARN = -20
    private const val FAILED = -25
    private const val FILE_TYPE_MASK = 0xF000
    private const val REGULAR = 0x8000
    private const val HEAD = 32
    private const val MAX_TOTAL = 2L shl 30
    private const val MIN_FREE = 1L shl 30

    private val api: ArchiveApi by lazy {
        Native.load(extractNative(home, "/native/archive.dll", "archive", "run desktop/native/libarchive.bat").absolutePath, ArchiveApi::class.java)
    }

    private fun message(a: Pointer) = api.archive_error_string(a).orEmpty()

    private fun isCut(msg: String) = msg.startsWith("Truncated") || msg == "I/O error when unstoring file"

    private class Entry(val file: File?, val cut: Boolean, val failed: Boolean, val big: Boolean)

    private fun copyEntry(a: Pointer, name: String, target: File, room: Long, keep: (String, ByteArray) -> Boolean): Entry {
        val buf = ByteArray(65536)
        var out: java.io.OutputStream? = null
        var cut = false
        var failed = false
        var big = false
        var rejected = false
        var size = 0L
        try {
            while (true) {
                val n = api.archive_read_data(a, buf, buf.size.toLong())
                if (n == 0L) break
                if (n < 0) {
                    val msg = message(a)
                    if (isCut(msg)) cut = true else if (n.toInt() == FAILED) failed = true else throw IllegalStateException(msg)
                    break
                }
                if (out == null) {
                    if (!keep(name, buf.copyOf(minOf(n.toInt(), HEAD)))) {
                        rejected = true
                        api.archive_read_data_skip(a)
                        break
                    }
                    out = target.outputStream()
                }
                out.write(buf, 0, n.toInt())
                size += n
                if (size > room || target.parentFile.usableSpace < MIN_FREE) {
                    big = true
                    break
                }
            }
        } finally {
            out?.close()
        }
        if (out == null && !rejected && keep(name, ByteArray(0))) target.createNewFile() else if (out == null) return Entry(null, cut, failed, big)
        return Entry(target, cut, failed, big)
    }

    fun extract(archive: File, dir: File, keep: (String, ByteArray) -> Boolean): Extracted {
        val a = api.archive_read_new()
        try {
            api.archive_read_support_format_rar(a)
            api.archive_read_support_format_rar5(a)
            api.archive_read_support_format_zip(a)
            api.archive_read_set_options(a, "hdrcharset=UTF-8")
            check(api.archive_read_open_filename_w(a, WString(archive.absolutePath), 65536) == OK) { message(a) }
            val found = ArrayList<Pair<String, File>>()
            val failed = ArrayList<Int>()
            var cut = false
            var tooBig = false
            var total = 0L
            val entry = PointerByReference()
            while (true) {
                val r = api.archive_read_next_header(a, entry)
                if (r == EOF) break
                if (r != OK && r != WARN) {
                    val msg = message(a)
                    if (!isCut(msg)) throw IllegalStateException(msg)
                    cut = true
                    break
                }
                val e = entry.value
                if (api.archive_entry_filetype(e) and FILE_TYPE_MASK != REGULAR) continue
                val name = (api.archive_entry_pathname_utf8(e) ?: api.archive_entry_pathname(e))?.getString(0, "UTF-8")?.replace('\\', '/') ?: continue
                val got = copyEntry(a, name, File(dir, "${found.size}"), MAX_TOTAL - total, keep)
                got.file?.let {
                    found += name to it
                    if (got.failed) failed += found.size - 1
                    total += it.length()
                }
                if (got.cut) {
                    cut = true
                    break
                }
                if (got.big || total >= MAX_TOTAL || dir.usableSpace < MIN_FREE) {
                    tooBig = true
                    break
                }
            }
            return Extracted(found, cut, tooBig, failed)
        } finally {
            api.archive_read_free(a)
        }
    }
}
