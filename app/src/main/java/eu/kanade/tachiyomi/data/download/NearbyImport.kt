package eu.kanade.tachiyomi.data.download

import android.content.Context
import chimahon.chardict.CharacterDictionary
import chimahon.nearby.NearbyClient
import chimahon.nearby.NearbyDevices
import chimahon.nearby.NearbyHost
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.ocr.volumeOcrStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.File
import java.net.URLEncoder
import java.util.zip.ZipFile

internal class NearbyImport(
    private val context: Context,
    private val writer: PackWriter,
    private val status: suspend (String) -> Unit,
    private val progress: (bytes: Long, total: Long) -> Unit,
) {
    class Offer(val device: NearbyDevices.Device, val have: NearbyClient.Have)

    private val client = NearbyDevices.client()
    private var chardictDone = false

    suspend fun offers(mediaId: Long, wanted: Collection<Int>): Map<Int, Offer> = withContext(Dispatchers.IO) {
        val c = client ?: return@withContext emptyMap()
        val devices = NearbyDevices.reachable(context)
        log("${devices.size} paired device(s) on this Wi-Fi: ${devices.joinToString { it.name }}")
        if (devices.isEmpty()) return@withContext emptyMap()
        wanted.sorted().mapNotNull { vol ->
            val hit = devices.firstNotNullOfOrNull { d -> c.have(d.address, d.name, mediaId, vol)?.let { Offer(d, it) } }
            log(if (hit == null) "vol. $vol is on no nearby device" else "vol. $vol is on ${hit.device.name} (${hit.have.size} B)")
            hit?.let { vol to it }
        }.toMap()
    }

    suspend fun place(mediaId: Long, vol: Int, offer: Offer, dir: UniFile, title: String): Boolean = withContext(Dispatchers.IO) {
        val c = client ?: return@withContext false
        val (to, name) = writer.target(dir, offer.have.name, title) ?: run { log("vol. $vol is already here"); return@withContext false }
        val d = offer.device
        val part = File(File(context.cacheDir, "nearby").apply { mkdirs() }, "$mediaId-$vol.part")
        status("Nearby: vol. $vol from ${d.name}")
        val transfers = NearbyHost.transfers(context)
        val id = transfers.begin(title, vol, d.name, true, offer.have.size)
        var shown = 0L
        val ok = c.fetch(d.address, d.name, "/vol?anilist=$mediaId&vol=$vol", part, offer.have.size) {
            progress(it, offer.have.size)
            if (it - shown >= 256 * 1024) { shown = it; transfers.progress(id, it) }
        }
        transfers.end(id, ok)
        if (!ok) { log("vol. $vol from ${d.name} did not finish; ${part.length()} of ${offer.have.size} B kept for the next try"); return@withContext false }
        writer.save(to, name) { out -> part.inputStream().use { it.copyTo(out) } }
        part.delete()
        val placed = to.findFile(name) ?: return@withContext false
        log("vol. $vol placed as $name")
        if (offer.have.ocr) {
            val text = c.text(d.address, d.name, "/ocr?anilist=$mediaId&vol=$vol")
            val saved = text?.let { runCatching { volumeOcrStorage(placed)?.write(it) }.getOrNull() } == true
            log(if (saved) "vol. $vol OCR file saved" else "vol. $vol OCR file not saved")
        }
        chardict(c, offer)
        true
    }

    private fun chardict(c: NearbyClient, offer: Offer) {
        val work = offer.have.work
        if (chardictDone || !offer.have.chardict || work.isBlank()) return
        chardictDone = true
        if (!CharacterDictionary.enabled(context) || CharacterDictionary.ownFolder(context, work) != null) return
        val d = offer.device
        val zip = File(context.cacheDir, "nearby/chardict.zip").apply { parentFile?.mkdirs(); delete() }
        val tmp = File(context.cacheDir, "nearby/chardict").apply { deleteRecursively(); mkdirs() }
        try {
            if (!c.fetch(d.address, d.name, "/chardict?work=${URLEncoder.encode(work, "UTF-8")}", zip, 0)) return log("character folder of $work not received")
            ZipFile(zip).use { z ->
                z.entries().asSequence().filter { !it.isDirectory }.forEach { e ->
                    val out = File(tmp, e.name)
                    require(out.canonicalPath.startsWith(tmp.canonicalPath + File.separator)) { "bad path ${e.name}" }
                    out.parentFile?.mkdirs()
                    z.getInputStream(e).use { i -> out.outputStream().use { i.copyTo(it) } }
                }
            }
            CharacterDictionary.install(context, work, tmp, null)
            log("character folder of $work installed")
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Nearby: character folder of $work failed" }
        } finally {
            zip.delete(); tmp.deleteRecursively()
        }
    }

    private fun log(text: String) = logcat(LogPriority.INFO) { "Nearby: $text" }
}
