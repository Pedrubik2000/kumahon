package chimahon.nearby

import kumahub.srs.PeerSync
import kumahub.srs.hub.HubStore
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

class NearbyClient(private val me: HubStore, private val log: (String) -> Unit = {}, private val refused: (device: String) -> Unit = {}) {
    class Have(val size: Long, val name: String, val tag: String, val ocr: Boolean, val chardict: Boolean, val work: String)

    private fun secret(device: String) = me.secretsOf(device).firstOrNull()

    private fun denied(device: String, code: Int) {
        log("Nearby: $device answered $code: the pairing is broken, pair again")
        refused(device)
    }

    fun have(address: String, device: String, anilist: Long, vol: Int): Have? {
        val s = secret(device) ?: return null
        val c = PeerSync.open(address, "/have?anilist=$anilist&vol=$vol", me.hubName, s)
        if (c.responseCode == 403) { denied(device, 403); return null }
        if (c.responseCode != 200) return null
        val body = c.inputStream.readBytes()
        if (!PeerSync.verify(s, body, c.getHeaderField("X-Sig"))) { denied(device, 200); return null }
        return try {
            JSONObject(String(body)).takeIf { it.optBoolean("has") }?.let {
                Have(it.getLong("size"), it.getString("name"), it.optString("tag"), it.optBoolean("ocr"), it.optBoolean("chardict"), it.optString("work"))
            }
        } catch (e: Exception) {
            log("Nearby: $device sent an answer that does not read: $e")
            null
        }
    }

    fun fetch(address: String, device: String, path: String, part: File, onBytes: (bytes: Long, total: Long) -> Unit = { _, _ -> }): Boolean {
        val s = secret(device) ?: return false
        repeat(ATTEMPTS) {
            val from = part.length()
            try {
                val c = PeerSync.open(address, path, me.hubName, s, from = from)
                val total = when (c.responseCode) {
                    200 -> c.getHeaderField("Content-Length")?.toLongOrNull() ?: -1
                    206 -> c.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: -1
                    416 -> {
                        val all = c.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull()
                        if (all == from) return true
                        part.delete()
                        return@repeat
                    }
                    403 -> { denied(device, 403); return false }
                    503 -> { log("Nearby: $device is busy"); return false }
                    else -> { log("Nearby: $device answered ${c.responseCode} for $path"); return false }
                }
                val append = c.responseCode == 206
                if (!append) part.delete()
                if (append) log("Nearby: resuming $path at $from of $total")
                RandomAccessFile(part, "rw").use { raf ->
                    raf.seek(if (append) from else 0)
                    val buf = ByteArray(64 * 1024)
                    c.inputStream.use { i ->
                        while (true) {
                            val n = i.read(buf)
                            if (n < 0) break
                            raf.write(buf, 0, n)
                            onBytes(raf.filePointer, total)
                        }
                    }
                }
                if (total >= 0 && part.length() == total) return true
                if (total < 0) return true
            } catch (e: IOException) { log("Nearby: $path interrupted at ${part.length()}: $e") }
        }
        return false
    }

    fun text(address: String, device: String, path: String): String? {
        val s = secret(device) ?: return null
        return try {
            val c = PeerSync.open(address, path, me.hubName, s)
            if (c.responseCode == 403) denied(device, 403)
            if (c.responseCode == 200) c.inputStream.readBytes().toString(Charsets.UTF_8) else null
        } catch (e: IOException) { log("Nearby: $path: $e"); null }
    }

    companion object { const val ATTEMPTS = 4 }
}
