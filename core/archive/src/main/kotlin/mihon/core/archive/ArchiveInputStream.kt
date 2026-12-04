package mihon.core.archive

import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import me.zhanghai.android.libarchive.ArchiveException
import java.io.InputStream
import java.nio.ByteBuffer
import kotlin.concurrent.Volatile
import mihon.core.archive.ArchiveEntry as MihonArchiveEntry

class ArchiveInputStream(
    buffer: Long,
    size: Long,
    // SY -->
    encrypted: Boolean,
    // SY <--
) : InputStream() {
    private val lock = Any()

    @Volatile
    private var isClosed = false

    /**
     * kumahon: the file ended inside an entry (a hoster's cut-short upload). That entry
     * reads as far as it goes, then the archive ends there, so the pages before it still open and unpack.
     */
    var truncated = false
        private set

    private inline fun <T> orEnd(end: T, block: () -> T): T = try {
        block()
    } catch (e: ArchiveException) {
        // "Truncated input file" skipping an entry; RAR5 says "I/O error when unstoring file" reading a stored one
        val msg = e.message.orEmpty()
        if (!msg.startsWith("Truncated") && msg != "I/O error when unstoring file") throw e
        truncated = true
        end
    }

    private val archive = Archive.readNew()

    init {
        try {
            // SY -->
            if (encrypted) {
                Archive.readAddPassphrase(archive, CbzCrypto.getDecryptedPasswordCbz())
            }
            // SY <--
            Archive.setCharset(archive, Charsets.UTF_8.name().toByteArray())
            Archive.readSupportFilterAll(archive)
            Archive.readSupportFormatAll(archive)
            Archive.readOpenMemoryUnsafe(archive, buffer, size)
        } catch (e: ArchiveException) {
            close()
            throw e
        }
    }

    private val oneByteBuffer = ByteBuffer.allocateDirect(1)

    override fun read(): Int {
        read(oneByteBuffer)
        return if (oneByteBuffer.hasRemaining()) oneByteBuffer.get().toUByte().toInt() else -1
    }

    /**
     * Reads into b[off, off + len) only. It used to clear() the wrapped buffer, which made libarchive fill the
     * whole array from index 0 and return up to b.size bytes for a smaller request: a caller that trusts the
     * count (BitmapFactory's native stream adaptor) then copied past its own buffer and the process died with
     * SIGSEGV a moment later (the page-bar preview on a .cbz volume, 2026-11-28).
     */
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (truncated) return -1
        val buffer = ByteBuffer.wrap(b, off, len)
        orEnd(Unit) { Archive.readData(archive, buffer) }
        val count = buffer.position() - off
        return if (count > 0) count else -1
    }

    private fun read(buffer: ByteBuffer) {
        buffer.clear()
        if (!truncated) orEnd(Unit) { Archive.readData(archive, buffer) }
        buffer.flip()
    }

    override fun close() {
        synchronized(lock) {
            if (isClosed) return
            isClosed = true
        }

        Archive.readFree(archive)
    }

    fun getNextEntry(): MihonArchiveEntry? {
        if (truncated) return null
        return orEnd(0L) { Archive.readNextHeader(archive) }.takeUnless { it == 0L }?.let { entry ->
            val name = ArchiveEntry.pathnameUtf8(entry) ?: ArchiveEntry.pathname(entry)?.decodeToString() ?: return null
            val isFile = ArchiveEntry.filetype(entry) == ArchiveEntry.AE_IFREG
            // SY -->
            val isEncrypted = ArchiveEntry.isEncrypted(entry)
            // SY <--
            MihonArchiveEntry(
                name,
                isFile,
                // SY -->
                isEncrypted,
                // SY <--
            )
        }
    }
}
