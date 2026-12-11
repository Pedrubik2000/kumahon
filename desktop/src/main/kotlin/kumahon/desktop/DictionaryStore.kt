package kumahon.desktop

import chimahon.DictionaryLayout
import chimahon.DictionaryPaths
import chimahon.HoshiDicts
import chimahon.settings.DictTitles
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

    @Volatile var onSync: () -> Unit = {}

    fun readable(): Boolean = !orderFile.exists() || runCatching { JSONObject(orderFile.readText()) }.isSuccess

    @Synchronized
    fun import(zip: File): String {
        closeSession()
        root.mkdirs()
        clearLeftovers()
        val tmp = Files.createTempDirectory(root.toPath(), ".import").toFile()
        try {
            val title = titleOf(zip)
            val name = safeName(title)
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
            val (order, disabled) = readOrder()
            writeOrder(if (name in order) order else order + name, disabled - name)
            if (name != title) writeTitles(readTitles() + (name to title))
            return name
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Synchronized
    fun remove(name: String) {
        closeSession()
        for (type in DictionaryLayout.TYPES) File(File(root, type), name).deleteRecursively()
        val (order, disabled) = readOrder()
        writeTitles(readTitles() - name)
        val left = order - name
        val here = DictionaryLayout.names(root)
        val on = left.filter { it in here && it !in disabled }
        val first = left.firstOrNull { it in here }
        writeOrder(left, if (on.isEmpty() && first != null) disabled - first - name else disabled - name)
    }

    fun list(): List<String> = ordered(readOrder())

    @Synchronized
    fun setOrder(names: List<String>) {
        writeOrder(names, readOrder().second)
    }

    class Entry(val name: String, val types: List<String>, val enabled: Boolean, val missing: Boolean, val title: String = name)

    fun entries(): List<Entry> = readOrder().let { (order, disabled) -> entries(order, disabled) }

    private fun entries(order: List<String>, disabled: Set<String>): List<Entry> {
        val all = DictionaryLayout.names(root)
        val titles = readTitles()
        val dirs = DictionaryLayout.TYPES.map { File(root, it) }
        return (order + all.filter { it !in order }).map { n ->
            Entry(n, DictionaryLayout.TYPES.filter { File(File(root, it), n).isDirectory }, n !in disabled, n !in all, if (n !in all) n else titles[n] ?: DictTitles.of(dirs, n) ?: n)
        }
    }

    @Synchronized
    fun setState(names: List<String>, disabled: Set<String>) = writeOrder(names, disabled)

    @Synchronized
    fun setEnabled(name: String, on: Boolean): Boolean {
        val (order, disabled) = readOrder()
        val all = DictionaryLayout.names(root)
        if (!on && all.none { it != name && it !in disabled }) return false
        writeOrder(order + all.filter { it !in order }, if (on) disabled - name else disabled + name)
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

    private fun ordered(o: Pair<List<String>, Set<String>>) = DictionaryLayout.finalNames(DictionaryLayout.names(root), o.first, emptySet()).filter { it !in o.second }

    private fun raw(): JSONObject = runCatching { JSONObject(orderFile.readText()) }.getOrDefault(JSONObject())

    private fun strings(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }

    private fun slots(j: JSONObject): List<JSONObject> = (0 until (j.optJSONArray("profiles")?.length() ?: 0)).mapNotNull { j.optJSONArray("profiles")!!.optJSONObject(it) }

    fun profiles(): List<Pair<String, String>> = listOf(MAIN to "Main") + slots(raw()).map { it.optString("id") to it.optString("name") }

    fun activeId(): String = raw().optString("active").takeIf { id -> profiles().any { it.first == id } } ?: MAIN

    private fun readState(j: JSONObject, id: String): Pair<List<String>, Set<String>> {
        val o = if (id == MAIN) j else slots(j).firstOrNull { it.optString("id") == id } ?: JSONObject()
        return strings(o.optJSONArray("dictionaryOrder")) to strings(o.optJSONArray("disabled")).toSet()
    }

    private fun readOrder(): Pair<List<String>, Set<String>> = raw().let { readState(it, activeIdOf(it)) }

    private fun activeIdOf(j: JSONObject) = j.optString("active").takeIf { id -> id == MAIN || slots(j).any { it.optString("id") == id } } ?: MAIN

    private fun save(j: JSONObject) {
        root.mkdirs()
        val part = File.createTempFile("order-", ".part", root)
        part.writeText(j.toString())
        try {
            Files.move(part.toPath(), orderFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: Exception) {
            part.delete()
            throw e
        }
    }

    private fun writeState(id: String, order: List<String>, disabled: Set<String>) {
        val j = raw()
        val target = if (id == MAIN) j else slots(j).firstOrNull { it.optString("id") == id } ?: return
        target.put("dictionaryOrder", JSONArray(order)).put("disabled", JSONArray(disabled.toList()))
        save(j)
    }

    private fun writeOrder(order: List<String>, disabled: Set<String>) = writeState(activeIdOf(raw()), order, disabled)

    @Synchronized
    fun setActive(id: String) {
        if (profiles().none { it.first == id }) return
        save(raw().put("active", id))
    }

    @Synchronized
    fun createProfile(id: String, name: String) {
        val j = raw()
        if (id == MAIN || slots(j).any { it.optString("id") == id }) return
        val arr = j.optJSONArray("profiles") ?: JSONArray().also { j.put("profiles", it) }
        arr.put(JSONObject().put("id", id).put("name", name).put("dictionaryOrder", JSONArray()).put("disabled", JSONArray()))
        save(j)
    }

    @Synchronized
    fun renameProfile(id: String, name: String) {
        val j = raw()
        slots(j).firstOrNull { it.optString("id") == id }?.let { it.put("name", name); save(j) }
    }

    @Synchronized
    fun deleteProfile(id: String) {
        val j = raw()
        if (id == MAIN) return
        val keep = slots(j).filter { it.optString("id") != id }
        j.put("profiles", JSONArray(keep))
        if (j.optString("active") == id) j.put("active", MAIN)
        save(j)
    }

    @Synchronized
    fun setProfileState(id: String, names: List<String>, disabled: Set<String>) = writeState(id, names, disabled)

    fun entriesOf(id: String): List<Entry> = readState(raw(), id).let { (order, disabled) -> entries(order, disabled) }

    private val titlesFile get() = File(root, "titles.json")

    private fun readTitles(): Map<String, String> = runCatching { JSONObject(titlesFile.readText()).let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }.getOrDefault(emptyMap())

    private fun writeTitles(m: Map<String, String>) {
        root.mkdirs()
        val part = File.createTempFile("titles-", ".part", root)
        part.writeText(JSONObject(m).toString())
        Files.move(part.toPath(), titlesFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun clearLeftovers() {
        root.listFiles { f -> f.name.startsWith(".import") }?.forEach { it.deleteRecursively() }
        for (type in DictionaryLayout.TYPES) File(root, type).listFiles { f -> f.name.startsWith(".") && f.name.endsWith(".tmp") }?.forEach { it.deleteRecursively() }
    }

    private fun titleOf(zip: File): String = (runCatching { ZipFile(zip) }.getOrNull() ?: throw IllegalArgumentException("it is not a zip file")).use { z ->
        val e = requireNotNull(z.getEntry("index.json")) { "it is not a Yomitan dictionary (no index.json)" }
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
        const val MAIN = "main"
        const val MAX_RESULTS = 20
        const val SCAN_LENGTH = 25
    }
}
