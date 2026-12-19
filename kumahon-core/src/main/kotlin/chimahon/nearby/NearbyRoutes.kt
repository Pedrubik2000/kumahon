package chimahon.nearby

import kumahub.srs.hub.HubServer
import net.greypanther.natsort.CaseInsensitiveSimpleNaturalComparator
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NearbyLibrary(
    val titleDir: (anilist: Long) -> LendNode?,
    val volumeNumber: (folder: String, name: String) -> Int?,
    val chardict: (anilist: Long) -> Pair<String, File>?,
    val chardictOf: (work: String) -> File?,
    val cache: File,
    val sending: (device: String, series: String, vol: Int, size: Long) -> Unit = { _, _, _, _ -> },
)

object NearbyRoutes {
    val ARCHIVES = setOf("cbz", "cbr", "cb7", "epub", "pdf", "zip", "rar")
    const val OCR_FOLDER = ".ocr_cache.json"
    const val OCR_SUFFIX = ".ocr.json"
    const val KEEP_ZIPS = 2
    @Volatile var graceMs = 5 * 60_000L

    class Page(val path: String, val node: LendNode)

    class Located(val source: LendNode, val name: String, val series: String, val size: Long, val tag: String, val ocr: LendNode?, val pages: List<Page> = emptyList()) {
        val isDir get() = source.isDirectory
    }

    private val locks = ConcurrentHashMap<String, Any>()
    private val pageOrder = CaseInsensitiveSimpleNaturalComparator.getInstance<String>()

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
        server.route("/ocr") { c ->
            val l = locate(lib, c.query)
            val ocr = l?.ocr
            if (ocr == null) none else HubServer.Reply(200, ByteArray(0), file = ocr.file ?: copied(lib.cache, "ocr-${c.query["anilist"]}-${c.query["vol"]}", l.tag, ocr, KEEP_ZIPS))
        }
        server.route("/chardict") { c ->
            val work = c.query["work"]
            val dir = work?.let(lib.chardictOf)
            if (work == null || dir == null) none else pagesOf(FileNode(dir)).let { p -> HubServer.Reply(200, ByteArray(0), file = zipped(lib.cache, "chardict-${digest(work).take(10)}", tag(p), p, 1)) }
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
        val all = dir.children()
        val hit = all.sortedBy { it.name }.firstOrNull { f ->
            !f.name.startsWith('.') && (f.isDirectory || extension(f.name) in ARCHIVES && f.length > 0) &&
                lib.volumeNumber(dir.name, f.name) == vol
        } ?: return null
        return if (hit.isDirectory) {
            val top = hit.children()
            val pages = pagesOf(hit, top).ifEmpty { return null }
            Located(hit, hit.name + ".cbz", dir.name, pages.sumOf { it.node.length }, tag(pages), top.firstOrNull { it.name == OCR_FOLDER && it.length > 0 }, pages)
        } else {
            val ext = extension(hit.name)
            val name = if (ext == "zip") hit.name.substringBeforeLast('.') + ".cbz" else hit.name
            Located(hit, name, dir.name, hit.length, digest("$name:${hit.length}:${hit.lastModified}").take(16),
                if (ext == "cbz") all.firstOrNull { it.name == hit.name + OCR_SUFFIX && it.length > 0 } else null)
        }
    }

    fun fileOf(lib: NearbyLibrary, anilist: Long, vol: Int, l: Located): File =
        if (l.isDir) zipped(lib.cache, "vol-$anilist-$vol", l.tag, l.pages, KEEP_ZIPS)
        else l.source.file ?: copied(lib.cache, "arc-$anilist-$vol", l.tag, l.source, KEEP_ZIPS)

    fun pagesOf(dir: LendNode, top: List<LendNode> = dir.children()): List<Page> {
        val out = mutableListOf<Page>()
        fun walk(nodes: List<LendNode>, prefix: String) {
            nodes.filter { !it.name.startsWith('.') }.forEach { n -> if (n.isDirectory) walk(n.children(), prefix + n.name + "/") else out += Page(prefix + n.name, n) }
        }
        walk(top, "")
        return out.sortedWith { a, b -> pageOrder.compare(a.path, b.path) }
    }

    fun tag(pages: List<Page>): String = digest(pages.joinToString("|") { "${it.path}:${it.node.length}:${it.node.lastModified}" }).take(16)

    private fun extension(name: String) = name.substringAfterLast('.', "").lowercase()

    private fun digest(text: String) = MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    fun zipped(cache: File, prefix: String, tag: String, pages: List<Page>, keep: Int): File = cached(cache, prefix, tag, "zip", keep) { out ->
        ZipOutputStream(out).use { z ->
            z.setLevel(Deflater.NO_COMPRESSION)
            pages.forEach { p ->
                z.putNextEntry(ZipEntry(p.path).apply { time = 0 })
                p.node.open().use { it.copyTo(z) }
                z.closeEntry()
            }
        }
    }

    fun copied(cache: File, prefix: String, tag: String, node: LendNode, keep: Int): File = cached(cache, prefix, tag, "bin", keep) { out ->
        out.use { o -> node.open().use { it.copyTo(o) } }
    }

    private fun cached(cache: File, prefix: String, tag: String, ext: String, keep: Int, write: (OutputStream) -> Unit): File = synchronized(locks.getOrPut(prefix) { Any() }) {
        cache.mkdirs()
        val out = File(cache, "$prefix-$tag.$ext")
        if (!out.isFile) {
            val now = System.currentTimeMillis()
            cache.listFiles { f -> f.name.startsWith("$prefix-") && f != out && now - f.lastModified() > graceMs }?.forEach { it.delete() }
            val tmp = File(cache, out.name + ".tmp")
            write(tmp.outputStream().buffered())
            check(tmp.renameTo(out)) { "cache ${out.name}" }
        }
        out.setLastModified(System.currentTimeMillis())
        val family = prefix.substringBefore('-') + "-"
        cache.listFiles { f -> f.name.startsWith(family) && f.name.endsWith(".$ext") }.orEmpty()
            .sortedByDescending { it.lastModified() }.drop(keep).filter { it != out && System.currentTimeMillis() - it.lastModified() > graceMs }.forEach { it.delete() }
        out
    }
}
