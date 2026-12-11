package eu.kanade.tachiyomi.data.download

import android.content.Context
import chimahon.chardict.CharacterDictionary
import chimahon.nearby.NearbyClient
import chimahon.nearby.NearbyDevices
import chimahon.nearby.NearbyHost
import chimahon.nearby.NearbyOrder
import chimahon.nearby.NearbyRoutes
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.ocr.SidecarOcrStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import java.io.File
import java.net.URLEncoder
import java.util.zip.ZipFile

internal class NearbyImport(
    private val context: Context,
    private val writer: PackWriter,
    private val status: suspend (String) -> Unit,
    private val progress: (bytes: Long, total: Long) -> Unit,
    private val checkCancelled: () -> Unit,
) {
    class Offer(val device: NearbyDevices.Device, val have: NearbyClient.Have)

    private val client = NearbyDevices.client(context)
    private var devices: List<NearbyDevices.Device>? = null
    private val failed = mutableSetOf<String>()
    private var chardictDone = false

    suspend fun offers(mediaId: Long, wanted: Collection<Int>): Map<Int, Offer> = withContext(Dispatchers.IO) {
        val c = client
        if (NearbyDevices.paired(context).isEmpty()) return@withContext emptyMap()
        val here = devices ?: NearbyDevices.reachable(context).also {
            devices = it
            log("${it.size} paired device(s) on this Wi-Fi: ${it.joinToString { d -> d.name }}")
        }
        wanted.sorted().mapNotNull { vol ->
            val hit = here.filter { it.name !in failed }.firstNotNullOfOrNull { d ->
                try {
                    c.have(d.address, d.name, mediaId, vol)?.let { Offer(d, it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("${d.name} did not answer: $e")
                    failed += d.name
                    null
                }
            }
            log(if (hit == null) "vol. $vol is on no nearby device" else "vol. $vol is on ${hit.device.name} (${hit.have.size} B)")
            hit?.let { vol to it }
        }.toMap()
    }

    suspend fun place(mediaId: Long, vol: Int, offer: Offer, dir: UniFile, title: String): Boolean = withContext(Dispatchers.IO) {
        val c = client
        val (to, name) = writer.target(dir, offer.have.name, title) ?: run { log("vol. $vol is already here"); return@withContext false }
        val d = offer.device
        val part = File(File(context.cacheDir, "nearby/in").apply { mkdirs() }, NearbyOrder.partName(d.name, offer.have.tag, mediaId, vol))
        status(context.stringResource(MR.strings.nearby_status_from, vol, d.name))
        val transfers = NearbyHost.transfers(context)
        val id = transfers.begin(title, vol, d.name, true, offer.have.size)
        var shown = 0L
        val ok = try {
            c.fetch(d.address, d.name, "/vol?anilist=$mediaId&vol=$vol", part) { bytes, total ->
                checkCancelled()
                val now = System.nanoTime()
                if (now - shown >= SHOW_NS) {
                    shown = now
                    progress(bytes, total)
                    transfers.progress(id, bytes)
                }
            }
        } catch (e: Exception) {
            transfers.end(id, false)
            throw e
        }
        transfers.end(id, ok)
        if (!ok) { log("vol. $vol from ${d.name} did not finish; ${part.length()} B kept for the next try"); return@withContext false }
        if (name.substringAfterLast('.').lowercase() in ZIPPED && !NearbyOrder.readableZip(part)) {
            part.delete()
            log("vol. $vol from ${d.name} is not a readable archive: deleted, not delivered")
            return@withContext false
        }
        writer.save(to, name) { out -> part.inputStream().use { it.copyTo(out) } } ?: run { log("vol. $vol: $name appeared meanwhile"); part.delete(); return@withContext false }
        part.delete()
        log("vol. $vol placed as $name")
        try {
            val sidecar = "$name${NearbyRoutes.OCR_SUFFIX}"
            if (offer.have.ocr && name.endsWith(".cbz", true) && to.findFile(sidecar) == null) {
                val saved = c.text(d.address, d.name, "/ocr?anilist=$mediaId&vol=$vol")?.let { SidecarOcrStorage(to, sidecar).write(it) } == true
                log(if (saved) "vol. $vol OCR file saved" else "vol. $vol OCR file not saved")
            }
            chardict(c, offer)
        } catch (e: Exception) {
            checkCancelled()
            logcat(LogPriority.WARN, e) { "Nearby: vol. $vol extras failed" }
        }
        true
    }

    private fun chardict(c: NearbyClient, offer: Offer) {
        val work = offer.have.work
        if (chardictDone || !offer.have.chardict || work.isBlank()) return
        chardictDone = true
        if (!CharacterDictionary.enabled(context) || CharacterDictionary.ownFolder(context, work) != null) return
        val d = offer.device
        val scratch = System.nanoTime()
        val zip = File(context.cacheDir, "nearby/in/chardict-$scratch.zip").apply { parentFile?.mkdirs() }
        val tmp = File(context.cacheDir, "nearby/in/chardict-$scratch").apply { mkdirs() }
        try {
            if (!c.fetch(d.address, d.name, "/chardict?work=${URLEncoder.encode(work, "UTF-8")}", zip) { _, _ -> checkCancelled() }) return log("character folder of $work not received")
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

    private companion object {
        const val SHOW_NS = 500_000_000L
        val ZIPPED = setOf("cbz", "epub", "zip")
    }
}
