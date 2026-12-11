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
    fun archive_read_open_filename_w(a: Pointer, name: WString, block: Long): Int
    fun archive_read_next_header(a: Pointer, entry: PointerByReference): Int
    fun archive_entry_filetype(e: Pointer): Int
    fun archive_entry_pathname_utf8(e: Pointer): Pointer?
    fun archive_read_data(a: Pointer, buf: ByteArray, size: Long): Long
    fun archive_error_string(a: Pointer): String?
    fun archive_read_free(a: Pointer): Int
}

object LibArchive {
    var home: File = File(System.getProperty("java.io.tmpdir"), "kumahon")

    private const val EOF = 1
    private const val WARN = -20
    private const val FILE_TYPE_MASK = 0xF000
    private const val REGULAR = 0x8000

    private val api: ArchiveApi by lazy {
        Native.load(extractNative(home, "/native/archive.dll", "archive", "run desktop/native/libarchive.bat").absolutePath, ArchiveApi::class.java)
    }

    fun extract(archive: File, dir: File): List<Pair<String, File>> {
        val a = api.archive_read_new()
        try {
            api.archive_read_support_format_rar(a)
            api.archive_read_support_format_rar5(a)
            check(api.archive_read_open_filename_w(a, WString(archive.absolutePath), 65536) == 0) { api.archive_error_string(a).orEmpty() }
            val found = ArrayList<Pair<String, File>>()
            var partial: File? = null
            try {
                val entry = PointerByReference()
                val buf = ByteArray(65536)
                while (true) {
                    val r = api.archive_read_next_header(a, entry)
                    if (r == EOF) break
                    check(r >= WARN) { api.archive_error_string(a).orEmpty() }
                    val e = entry.value
                    if (api.archive_entry_filetype(e) and FILE_TYPE_MASK != REGULAR) continue
                    val name = api.archive_entry_pathname_utf8(e)?.getString(0, "UTF-8") ?: continue
                    val file = File(dir, "${found.size}").also { partial = it }
                    file.outputStream().use { out ->
                        while (true) {
                            val n = api.archive_read_data(a, buf, buf.size.toLong())
                            if (n == 0L) break
                            check(n > 0) { api.archive_error_string(a).orEmpty() }
                            out.write(buf, 0, n.toInt())
                        }
                    }
                    found += name.replace('\\', '/') to file
                }
            } catch (e: IllegalStateException) {
                partial?.delete()
                if (found.isEmpty()) throw e
            }
            return found
        } finally {
            api.archive_read_free(a)
        }
    }
}
