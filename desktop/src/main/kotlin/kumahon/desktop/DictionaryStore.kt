package kumahon.desktop

import chimahon.DictionaryLayout
import chimahon.DictionaryPaths
import chimahon.HoshiDicts
import chimahon.LookupResult2
import chimahon.LookupResult
import chimahon.lookup.LookupSource
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class DictionaryStore(private val root: File) : LookupSource {
    private var session: Long? = null
    private var configured = DictionaryPaths()
    private val orderFile = File(root, "order.json")

    @Synchronized
    fun import(zip: File): String {
        closeSession()
        root.mkdirs()
        clearLeftovers()
        val tmp = Files.createTempDirectory(root.toPath(), ".import").toFile()
        try {
            val name = safeName(titleOf(zip))
            val source = File(tmp, "in.zip")
            retitle(zip, name, source)
            val out = File(tmp, "out").apply { mkdirs() }
            val r = HoshiDicts.importDictionary(source.absolutePath, out.absolutePath)
            require(r.success) { r.title.ifBlank { "Import failed" } }
            val built = out.listFiles()!!.first { it.isDirectory }
            val types = listOf("term" to r.termCount, "frequency" to r.freqCount, "pitch" to r.pitchCount, "kanji" to r.kanjiCount).filter { it.second > 0 }
            require(types.isNotEmpty()) { "Dictionary has no recognizable entries" }
            for ((type, _) in types) {
                val typeDir = File(root, type).apply { mkdirs() }
                val staged = File(typeDir, ".$name.tmp")
                staged.deleteRecursively()
                built.copyRecursively(staged, overwrite = true)
                val dest = File(typeDir, name)
                dest.deleteRecursively()
                check(staged.renameTo(dest)) { "Could not place $name in $type" }
            }
            val (order, enabled) = readOrder()
            if (name !in order) writeOrder(order + name, if (enabled.isNotEmpty()) enabled + name else enabled)
            return name
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Synchronized
    fun remove(name: String) {
        closeSession()
        for (type in DictionaryLayout.TYPES) File(File(root, type), name).deleteRecursively()
        val (order, enabled) = readOrder()
        writeOrder(order - name, enabled - name)
    }

    @Synchronized
    fun list(): List<String> = ordered(readOrder())

    @Synchronized
    fun setOrder(names: List<String>) {
        writeOrder(names, readOrder().second)
    }

    class Entry(val name: String, val types: List<String>, val enabled: Boolean, val missing: Boolean)

    @Synchronized
    fun entries(): List<Entry> {
        val (order, enabled) = readOrder()
        val all = DictionaryLayout.names(root)
        val shown = DictionaryLayout.finalNames(all, order, emptySet())
        return (shown + order.filter { it !in all }).map { n ->
            Entry(n, DictionaryLayout.TYPES.filter { File(File(root, it), n).isDirectory }, enabled.isEmpty() || n in enabled, n !in all)
        }
    }

    @Synchronized
    fun setEnabled(name: String, on: Boolean): Boolean {
        val all = entries().filter { !it.missing }.map { it.name }
        val now = entries().filter { it.enabled && !it.missing }.map { it.name }.toSet()
        val next = if (on) now + name else now - name
        if (next.isEmpty()) return false
        writeOrder(readOrder().first.ifEmpty { all }, if (next.containsAll(all)) emptySet() else next)
        return true
    }

    override fun loadMedia(query: String, results: List<LookupResult>) = emptyMap<String, String>()

    override suspend fun checkExisting(expressions: List<String>) = emptySet<String>()

    @Synchronized
    override fun lookup(query: String) = LookupResult2(terms(query), emptyList(), emptyMap(), null)

    private fun terms(text: String): List<LookupResult> {
        val paths = DictionaryLayout.paths(root, ordered(readOrder()))
        if (paths.termPaths.isEmpty()) return emptyList()
        val s = session ?: HoshiDicts.createLookupObject().also { session = it }
        if (paths != configured) {
            HoshiDicts.rebuildQuery(s, paths.termPaths.toTypedArray(), paths.freqPaths.toTypedArray(), paths.pitchPaths.toTypedArray(), paths.kanjiPaths.toTypedArray())
            configured = paths
        }
        return HoshiDicts.lookup(s, text, MAX_RESULTS, SCAN_LENGTH).toList()
    }

    @Synchronized
    fun close() = closeSession()

    private fun closeSession() {
        session?.let(HoshiDicts::destroyLookupObject)
        session = null
        configured = DictionaryPaths()
    }

    private fun ordered(o: Pair<List<String>, Set<String>>) = DictionaryLayout.finalNames(DictionaryLayout.names(root), o.first, o.second)

    private fun readOrder(): Pair<List<String>, Set<String>> = runCatching {
        val j = JSONObject(orderFile.readText())
        fun strings(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }
        strings(j.optJSONArray("dictionaryOrder")) to strings(j.optJSONArray("enabledDictionaries")).toSet()
    }.getOrDefault(emptyList<String>() to emptySet())

    private fun writeOrder(order: List<String>, enabled: Set<String>) {
        root.mkdirs()
        val part = File.createTempFile("order-", ".part", root)
        part.writeText(JSONObject().put("dictionaryOrder", JSONArray(order)).put("enabledDictionaries", JSONArray(enabled.toList())).toString())
        try {
            Files.move(part.toPath(), orderFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: Exception) {
            part.delete()
            throw e
        }
    }

    private fun clearLeftovers() {
        root.listFiles { f -> f.name.startsWith(".import") }?.forEach { it.deleteRecursively() }
        for (type in DictionaryLayout.TYPES) File(root, type).listFiles { f -> f.name.startsWith(".") && f.name.endsWith(".tmp") }?.forEach { it.deleteRecursively() }
    }

    private fun titleOf(zip: File): String = ZipFile(zip).use { z ->
        val e = requireNotNull(z.getEntry("index.json")) { "Not a Yomitan dictionary: no index.json" }
        JSONObject(z.getInputStream(e).readBytes().toString(Charsets.UTF_8)).optString("title")
    }

    private fun safeName(title: String): String {
        val name = title.replace(Regex("[\\\\/:*?\"<>|]"), "_").trimEnd('.', ' ')
        require(name.isNotEmpty() && name != "." && name != "..") { "Unusable dictionary title: $title" }
        return name
    }

    private fun retitle(from: File, name: String, to: File) {
        ZipFile(from).use { z ->
            ZipOutputStream(to.outputStream()).use { out ->
                for (e in z.entries()) {
                    out.putNextEntry(ZipEntry(e.name))
                    val bytes = z.getInputStream(e).readBytes()
                    out.write(if (e.name == "index.json") JSONObject(bytes.toString(Charsets.UTF_8)).put("title", name).toString().toByteArray() else bytes)
                    out.closeEntry()
                }
            }
        }
    }

    companion object {
        const val MAX_RESULTS = 20
        const val SCAN_LENGTH = 25
    }
}
