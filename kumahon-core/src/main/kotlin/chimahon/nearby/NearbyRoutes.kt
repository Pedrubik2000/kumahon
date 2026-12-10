package chimahon.nearby

import kumahub.srs.hub.HubServer
import org.json.JSONObject
import java.io.File
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NearbyLibrary(
    val titleDir: (anilist: Long) -> File?,
    val volumeNumber: (folder: String, name: String) -> Int?,
    val chardict: (anilist: Long) -> Pair<String, File>?,
    val chardictOf: (work: String) -> File?,
    val cache: File,
    val allowed: (device: String) -> Boolean = { true },
    val sent: (device: String, series: String, vol: Int, size: Long) -> Unit = { _, _, _, _ -> },
)

object NearbyRoutes {
    val ARCHIVES = setOf("cbz", "cbr", "cb7", "epub", "pdf", "zip")
    const val OCR_FOLDER = ".ocr_cache.json"
    const val OCR_SUFFIX = ".ocr.json"

    class Volume(val file: File, val name: String, val ocr: File?, val series: String = "")

    private val lock = Any()

    fun install(server: HubServer, lib: NearbyLibrary) {
        fun guarded(path: String, block: (HubServer.Call) -> HubServer.Reply) =
            server.route(path) { c -> if (lib.allowed(c.device)) block(c) else HubServer.Reply(403, ByteArray(0)) }
        guarded("/have") { c -> HubServer.Reply(200, have(lib, c.query).toString().toByteArray()) }
        guarded("/vol") { c ->
            volume(lib, c.query)?.let {
                lib.sent(c.device, it.series, c.query["vol"]?.toIntOrNull() ?: 0, it.file.length())
                HubServer.Reply(200, ByteArray(0), file = it.file)
            } ?: HubServer.Reply(404, ByteArray(0))
        }
        guarded("/ocr") { c -> volume(lib, c.query)?.ocr?.let { HubServer.Reply(200, ByteArray(0), file = it) } ?: HubServer.Reply(404, ByteArray(0)) }
        guarded("/chardict") { c ->
            val dir = c.query["work"]?.let(lib.chardictOf)
            if (dir == null) HubServer.Reply(404, ByteArray(0)) else HubServer.Reply(200, ByteArray(0), file = zipped(lib.cache, "chardict", dir))
        }
    }

    fun have(lib: NearbyLibrary, q: Map<String, String>): JSONObject {
        val v = volume(lib, q) ?: return JSONObject().put("has", false)
        val cd = q["anilist"]?.toLongOrNull()?.let(lib.chardict)
        return JSONObject().put("has", true).put("size", v.file.length()).put("name", v.name).put("ocr", v.ocr != null)
            .put("chardict", cd != null).put("work", cd?.first ?: "")
    }

    fun volume(lib: NearbyLibrary, q: Map<String, String>): Volume? {
        val anilist = q["anilist"]?.toLongOrNull() ?: return null
        val vol = q["vol"]?.toIntOrNull() ?: return null
        val dir = lib.titleDir(anilist) ?: return null
        val hit = dir.listFiles().orEmpty().sortedBy { it.name }.firstOrNull { f ->
            !f.name.startsWith('.') && (f.isDirectory || f.extension.lowercase() in ARCHIVES && f.length() > 0) &&
                lib.volumeNumber(dir.name, f.name) == vol
        } ?: return null
        return if (hit.isDirectory) {
            val zip = zipped(lib.cache, "vol-$anilist-$vol", hit)
            Volume(zip, hit.name + ".cbz", File(hit, OCR_FOLDER).takeIf { it.length() > 0 }, dir.name)
        } else {
            val cbz = hit.extension.equals("cbz", true)
            Volume(hit, hit.nameWithoutExtension.takeIf { hit.extension.lowercase() == "zip" }?.plus(".cbz") ?: hit.name,
                if (cbz) File(dir, hit.name + OCR_SUFFIX).takeIf { it.length() > 0 } else null, dir.name)
        }
    }

    fun zipped(cache: File, prefix: String, dir: File): File = synchronized(lock) {
        cache.mkdirs()
        val files = dir.walkTopDown().filter { it.isFile && !it.name.startsWith('.') }.sortedBy { it.relativeTo(dir).path }.toList()
        val sig = files.joinToString("|") { "${it.relativeTo(dir).path}:${it.length()}:${it.lastModified()}" }.hashCode().toUInt()
        val out = File(cache, "$prefix-$sig.zip")
        if (!out.isFile) {
            cache.listFiles { f -> f.name.startsWith("$prefix-") }?.forEach { it.delete() }
            val tmp = File(cache, out.name + ".tmp")
            ZipOutputStream(tmp.outputStream().buffered()).use { z ->
                z.setLevel(Deflater.NO_COMPRESSION)
                files.forEach { f ->
                    z.putNextEntry(ZipEntry(f.relativeTo(dir).invariantSeparatorsPath).apply { time = 0 })
                    f.inputStream().use { it.copyTo(z) }
                    z.closeEntry()
                }
            }
            check(tmp.renameTo(out)) { "zip ${out.name}" }
        }
        out
    }
}
