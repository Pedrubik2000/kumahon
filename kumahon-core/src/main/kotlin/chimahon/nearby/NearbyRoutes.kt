package chimahon.nearby

import kumahub.srs.hub.HubServer
import net.greypanther.natsort.CaseInsensitiveSimpleNaturalComparator
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NearbyLibrary(
    val titleDir: (anilist: Long) -> File?,
    val volumeNumber: (folder: String, name: String) -> Int?,
    val chardict: (anilist: Long) -> Pair<String, File>?,
    val chardictOf: (work: String) -> File?,
    val cache: File,
    val sending: (device: String, series: String, vol: Int, size: Long) -> Unit = { _, _, _, _ -> },
)

object NearbyRoutes {
    val ARCHIVES = setOf("cbz", "cbr", "cb7", "epub", "pdf", "zip")
    const val OCR_FOLDER = ".ocr_cache.json"
    const val OCR_SUFFIX = ".ocr.json"
    const val KEEP_ZIPS = 2
    @Volatile var graceMs = 5 * 60_000L

    class Located(val source: File, val name: String, val series: String, val size: Long, val tag: String, val ocr: File?) {
        val isDir get() = source.isDirectory
    }

    private val locks = ConcurrentHashMap<String, Any>()
    private val pages = CaseInsensitiveSimpleNaturalComparator.getInstance<String>()

    fun install(server: HubServer, lib: NearbyLibrary) {
        val none = HubServer.Reply(404, ByteArray(0))
        server.route("/have") { c -> HubServer.Reply(200, have(lib, c.query).toString().toByteArray()) }
        server.route("/vol") { c ->
            val l = locate(lib, c.query)
            if (l == null) none else {
                val vol = c.query["vol"]?.toIntOrNull() ?: 0
                lib.sending(c.device, l.series, vol, l.size)
                HubServer.Reply(200, ByteArray(0), file = fileOf(lib, c.query["anilist"]?.toLongOrNull() ?: 0, vol, l))
            }
        }
        server.route("/ocr") { c -> locate(lib, c.query)?.ocr?.let { HubServer.Reply(200, ByteArray(0), file = it) } ?: none }
        server.route("/chardict") { c ->
            val work = c.query["work"]
            val dir = work?.let(lib.chardictOf)
            if (work == null || dir == null) none else HubServer.Reply(200, ByteArray(0), file = zipped(lib.cache, "chardict-${digest(work).take(10)}", tag(dir), dir, 1))
        }
    }

    fun have(lib: NearbyLibrary, q: Map<String, String>): JSONObject {
        val v = locate(lib, q) ?: return JSONObject().put("has", false)
        val cd = q["anilist"]?.toLongOrNull()?.let(lib.chardict)
        return JSONObject().put("has", true).put("size", v.size).put("name", v.name).put("tag", v.tag).put("ocr", v.ocr != null)
            .put("chardict", cd != null).put("work", cd?.first ?: "")
    }

    fun locate(lib: NearbyLibrary, q: Map<String, String>): Located? {
        val anilist = q["anilist"]?.toLongOrNull() ?: return null
        val vol = q["vol"]?.toIntOrNull() ?: return null
        val dir = lib.titleDir(anilist) ?: return null
        val hit = dir.listFiles().orEmpty().sortedBy { it.name }.firstOrNull { f ->
            !f.name.startsWith('.') && (f.isDirectory || f.extension.lowercase() in ARCHIVES && f.length() > 0) &&
                lib.volumeNumber(dir.name, f.name) == vol
        } ?: return null
        return if (hit.isDirectory) {
            val files = pagesOf(hit).ifEmpty { return null }
            Located(hit, hit.name + ".cbz", dir.name, files.sumOf { it.length() }, tag(hit), File(hit, OCR_FOLDER).takeIf { it.length() > 0 })
        } else {
            val name = if (hit.extension.lowercase() == "zip") hit.nameWithoutExtension + ".cbz" else hit.name
            Located(hit, name, dir.name, hit.length(), digest("$name:${hit.length()}:${hit.lastModified()}").take(16),
                if (hit.extension.equals("cbz", true)) File(dir, hit.name + OCR_SUFFIX).takeIf { it.length() > 0 } else null)
        }
    }

    fun fileOf(lib: NearbyLibrary, anilist: Long, vol: Int, l: Located): File =
        if (l.isDir) zipped(lib.cache, "vol-$anilist-$vol", l.tag, l.source, KEEP_ZIPS) else l.source

    fun pagesOf(dir: File): List<File> =
        dir.walkTopDown().filter { it.isFile && !it.name.startsWith('.') }.sortedWith { a, b -> pages.compare(a.relativeTo(dir).invariantSeparatorsPath, b.relativeTo(dir).invariantSeparatorsPath) }.toList()

    fun tag(dir: File): String = digest(pagesOf(dir).joinToString("|") { "${it.relativeTo(dir).invariantSeparatorsPath}:${it.length()}:${it.lastModified()}" }).take(16)

    private fun digest(text: String) = MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    fun zipped(cache: File, prefix: String, tag: String, dir: File, keep: Int): File = synchronized(locks.getOrPut(prefix) { Any() }) {
        cache.mkdirs()
        val out = File(cache, "$prefix-$tag.zip")
        if (!out.isFile) {
            val now = System.currentTimeMillis()
            cache.listFiles { f -> f.name.startsWith("$prefix-") && f != out && now - f.lastModified() > graceMs }?.forEach { it.delete() }
            val tmp = File(cache, out.name + ".tmp")
            ZipOutputStream(tmp.outputStream().buffered()).use { z ->
                z.setLevel(Deflater.NO_COMPRESSION)
                pagesOf(dir).forEach { f ->
                    z.putNextEntry(ZipEntry(f.relativeTo(dir).invariantSeparatorsPath).apply { time = 0 })
                    f.inputStream().use { it.copyTo(z) }
                    z.closeEntry()
                }
            }
            check(tmp.renameTo(out)) { "zip ${out.name}" }
        }
        out.setLastModified(System.currentTimeMillis())
        val family = prefix.substringBefore('-') + "-"
        cache.listFiles { f -> f.name.startsWith(family) && f.name.endsWith(".zip") }.orEmpty()
            .sortedByDescending { it.lastModified() }.drop(keep).filter { it != out && System.currentTimeMillis() - it.lastModified() > graceMs }.forEach { it.delete() }
        out
    }
}
