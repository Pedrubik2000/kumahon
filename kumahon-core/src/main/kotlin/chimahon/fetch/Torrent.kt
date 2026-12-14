package chimahon.fetch

import java.io.InputStream
import kumahub.torrent.Magnet
import kumahub.torrent.TorrentFile

class TorrentUnavailable(message: String) : Exception(message)

interface TorrentSession : AutoCloseable {
    val files: List<TorrentFile>
    fun open(idx: Int): InputStream
}

interface TorrentHost {
    suspend fun open(magnet: Magnet, check: () -> Unit = {}): TorrentSession
}

object NoTorrents : TorrentHost {
    override suspend fun open(magnet: Magnet, check: () -> Unit): TorrentSession = throw TorrentUnavailable(UNAVAILABLE)
    const val UNAVAILABLE = "The torrent engine (torrsrv.exe) is missing; reinstall kumahon"
}
