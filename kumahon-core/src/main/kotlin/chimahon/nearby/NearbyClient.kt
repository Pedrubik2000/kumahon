package chimahon.nearby

import kumahub.srs.PeerSync
import kumahub.srs.hub.HubStore
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

class NearbyClient(private val me: HubStore, private val log: (String) -> Unit = {}) {
    class Have(val size: Long, val name: String, val ocr: Boolean, val chardict: Boolean, val work: String)

    private fun secret(device: String) = me.secretOf(device)

    fun have(address: String, device: String, anilist: Long, vol: Int): Have? = try {
        val s = secret(device) ?: return null
        val c = PeerSync.open(address, "/have?anilist=$anilist&vol=$vol", me.hubName, s)
        if (c.responseCode != 200) return null
        val body = c.inputStream.readBytes()
        if (!PeerSync.verify(s, body, c.getHeaderField("X-Sig"))) return null
        JSONObject(String(body)).takeIf { it.optBoolean("has") }?.let {
            Have(it.getLong("size"), it.getString("name"), it.optBoolean("ocr"), it.optBoolean("chardict"), it.optString("work"))
        }
    } catch (e: Exception) { log("Nearby: $device $address /have: $e"); null }

    fun answers(address: String, device: String): Boolean = try {
        val s = secret(device)
        s != null && PeerSync.open(address, "/have?anilist=0&vol=0", me.hubName, s).responseCode == 200
    } catch (_: Exception) { false }

    fun fetch(address: String, device: String, path: String, part: File, size: Long, onBytes: (Long) -> Unit = {}): Boolean {
        val s = secret(device) ?: return false
        repeat(ATTEMPTS) {
            val from = NearbyOrder.resumeFrom(part.length(), size) ?: return true
            if (from == 0L) part.delete()
            try {
                val c = PeerSync.open(address, path, me.hubName, s, from = from)
                when (c.responseCode) {
                    200, 206 -> {
                        val append = c.responseCode == 206
                        if (!append) part.delete()
                        if (append) log("Nearby: resuming $path at $from of $size")
                        RandomAccessFile(part, "rw").use { raf ->
                            raf.seek(if (append) from else 0)
                            val buf = ByteArray(64 * 1024)
                            c.inputStream.use { i ->
                                while (true) { val n = i.read(buf); if (n < 0) break; raf.write(buf, 0, n); onBytes(raf.filePointer) }
                            }
                        }
                        if (size <= 0) return true
                    }
                    416 -> part.delete()
                    503 -> { log("Nearby: $device is busy"); return false }
                    else -> { log("Nearby: $device answered ${c.responseCode} for $path"); return false }
                }
            } catch (e: IOException) { log("Nearby: $path interrupted at ${part.length()}: $e") }
        }
        return NearbyOrder.resumeFrom(part.length(), size) == null
    }

    fun text(address: String, device: String, path: String): String? {
        return try {
            val c = PeerSync.open(address, path, me.hubName, secret(device) ?: return null)
            if (c.responseCode == 200) c.inputStream.readBytes().toString(Charsets.UTF_8) else null
        } catch (e: Exception) { log("Nearby: $path: $e"); null }
    }

    companion object { const val ATTEMPTS = 4 }
}
