package chimahon.fetch

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.InputStream
import java.net.URLDecoder

class Magnet(val hash: String, val trackers: List<String>) {
    companion object {
        private val hex = Regex("^[0-9a-fA-F]{40}$")

        fun parse(magnet: String): Magnet? {
            if (!magnet.startsWith("magnet:?")) return null
            val pairs = magnet.substringAfter('?').split('&').mapNotNull {
                val k = it.substringBefore('=', "")
                if (k.isEmpty() || '=' !in it) null else k to URLDecoder.decode(it.substringAfter('='), "UTF-8")
            }
            val hash = pairs.firstOrNull { it.first == "xt" && it.second.startsWith("urn:btih:") }?.second?.removePrefix("urn:btih:") ?: return null
            if (!hex.matches(hash)) return null
            return Magnet(hash.lowercase(), pairs.filter { it.first == "tr" }.map { it.second })
        }
    }
}

class TorrentFile(val idx: Int, val name: String, val size: Long)

class TorrentStatus(val ready: Boolean, val peers: Int, val files: List<TorrentFile>) {
    companion object {
        fun parse(text: String): TorrentStatus {
            val o: JsonObject = Json.parseToJsonElement(text).jsonObject
            val files = o["files"]?.jsonArray.orEmpty().map { f ->
                val x = f.jsonObject
                TorrentFile(x.getValue("idx").jsonPrimitive.long.toInt(), x.getValue("name").jsonPrimitive.content, x["size"]?.jsonPrimitive?.long ?: 0)
            }
            return TorrentStatus(o["hasInfo"]?.jsonPrimitive?.boolean ?: false, o["peers"]?.jsonPrimitive?.long?.toInt() ?: 0, files)
        }
    }
}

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
    const val UNAVAILABLE = "Torrents need kumapie's torrent engine"
}
