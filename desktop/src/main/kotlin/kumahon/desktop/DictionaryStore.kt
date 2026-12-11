package kumahon.desktop

import chimahon.DictionaryLayout
import chimahon.LookupResult
import chimahon.LookupResult2
import chimahon.lookup.HachidoriJson
import chimahon.lookup.LookupSource
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class DictionaryStore(private val root: File, private val host: EngineHost, legacy: File? = null, private val oldDicts: File? = null) : LookupSource {

    private val orderFile = File(root, "profiles.json")

    @Volatile var onSync: () -> Unit = {}

    init {
        val old = legacy?.let { File(it, "order.json") }
        if (old != null && old.isFile && !orderFile.exists()) {
            root.mkdirs()
            Files.move(old.toPath(), orderFile.toPath(), StandardCopyOption.ATOMIC_MOVE)
            File(root, MOVED).writeText("1")
            for (type in DictionaryLayout.TYPES) File(legacy, type).deleteRecursively()
        }
        host.changed = { onSync() }
    }

    fun oldNotice(): String? = oldDicts?.takeIf { it.isDirectory && DictMigration.hasDictionaries(it) }?.let { "Old dictionaries in ${it.path}: add them again." }

    fun moved(): Boolean = File(root, MOVED).exists()


    private fun engine(): Engine = host.engine ?: throw EngineDown(if (host.ready) NOT_RUNNING else STARTING)

    fun engineMessage(): String? = when {
        !host.ready -> STARTING
        host.engine?.client?.alive() != true -> NOT_RUNNING.also { host.retry() }
        else -> null
    }

    fun usable(): Boolean = readable() && engineMessage() == null

    fun readable(): Boolean = !orderFile.exists() || runCatching { JSONObject(orderFile.readText()) }.isSuccess

    private class Row(val name: String, val json: JSONObject) {
        val title: String get() = json.optString("title", name)
        val counts get() = listOf("terms", "freq", "pitch", "kanji").map { json.optLong(it) }
        val types get() = listOf("term", "frequency", "pitch", "kanji").filterIndexed { i, _ -> counts[i] > 0 }
    }

    private fun installed(): List<Row> {
        val a = try { engine().client.list() } catch (e: EngineDown) { throw e } catch (e: java.io.IOException) { throw EngineDown(NOT_RUNNING) }
        return (0 until a.length()).map { a.getJSONObject(it) }.map { Row(it.optString("folder"), it) }
    }

    @Synchronized
    fun import(zip: File): String {
        val report = engine().client.import(zip.absolutePath)
        require(report.optBoolean("success")) { report.optString("error").ifBlank { report.optString("title").ifBlank { "Import failed" } } }
        val folder = report.getString("folder")
        val (order, disabled) = readOrder()
        writeOrder(if (folder in order) order else order + folder, disabled - folder)
        File(root, MOVED).delete()
        return folder
    }

    @Synchronized
    fun remove(name: String) {
        val c = engine().client
        check(c.remove(name)) { "The dictionary could not be removed." }
        val (order, disabled) = readOrder()
        val here = installed().map { it.name }
        val left = order - name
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
        val rows = installed().associateBy { it.name }
        return (order + rows.keys.filter { it !in order }).distinct().map { n ->
            val r = rows[n]
            Entry(n, r?.types.orEmpty(), n !in disabled, r == null, r?.title ?: n)
        }
    }

    @Synchronized
    fun setState(names: List<String>, disabled: Set<String>) = writeOrder(names, disabled)

    @Synchronized
    fun setEnabled(name: String, on: Boolean): Boolean {
        val (order, disabled) = readOrder()
        val all = installed().map { it.name }
        if (!on && all.none { it != name && it !in disabled }) return false
        writeOrder(order + all.filter { it !in order }, if (on) disabled - name else disabled + name)
        return true
    }

    override fun loadMedia(query: String, results: List<LookupResult>): Map<String, String> {
        val client = host.engine?.client ?: return emptyMap()
        val wanted = linkedSetOf<Pair<String, String>>()
        for (r in results) for (g in r.term.glossaries) for (p in imagePaths(g.glossary)) if (wanted.size < MAX_MEDIA) wanted += g.dictName to p
        val out = LinkedHashMap<String, String>()
        for ((dict, path) in wanted) {
            val bytes = runCatching { client.media(dict, path) }.getOrNull()?.takeIf { it.size <= MAX_MEDIA_BYTES } ?: continue
            val uri = "data:${mime(path)};base64," + java.util.Base64.getEncoder().encodeToString(bytes)
            for (candidate in setOf(path, path.removePrefix("./"), path.removePrefix("/"))) out[dict + NUL + candidate] = uri
        }
        return out
    }

    private fun imagePaths(glossary: String): Set<String> {
        val text = glossary.trim()
        if (!(text.startsWith("{") || text.startsWith("[")) || !(text.contains("\"img\"") || text.contains("\"image\""))) return emptySet()
        val found = linkedSetOf<String>()
        fun walk(x: Any?) {
            when (x) {
                is JSONObject -> {
                    if (x.optString("tag") == "img" || x.optString("type") == "image") (x.optString("path").ifBlank { x.optString("src") }).takeIf { it.isNotBlank() }?.let(found::add)
                    x.keys().forEach { walk(x.opt(it)) }
                }
                is JSONArray -> for (i in 0 until x.length()) walk(x.opt(i))
            }
        }
        runCatching { walk(if (text.startsWith("[")) JSONArray(text) else JSONObject(text)) }
        return found
    }

    private fun mime(path: String) = when (path.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "svg" -> "image/svg+xml"
        "bmp" -> "image/bmp"
        else -> "image/png"
    }

    override suspend fun checkExisting(expressions: List<String>) = emptySet<String>()

    @Synchronized
    override fun lookup(query: String): LookupResult2 {
        val e = host.engine ?: return LookupResult2(emptyList(), emptyList(), emptyMap(), if (host.ready) NOT_RUNNING.also { host.retry() } else STARTING)
        val c = e.client
        return try {
            val have = installed().map { it.name }
            val wanted = ordered(readOrder(), have)
            HachidoriJson.lookup(c.lookup(query, MAX_RESULTS, SCAN_LENGTH, "ja", wanted), c.styles())
        } catch (x: java.io.IOException) {
            host.retry()
            LookupResult2(emptyList(), emptyList(), emptyMap(), NOT_RUNNING)
        } catch (x: Exception) {
            LookupResult2(emptyList(), emptyList(), emptyMap(), x.message ?: x.toString())
        }
    }

    fun close() {}

    private fun ordered(o: Pair<List<String>, Set<String>>, all: List<String> = installed().map { it.name }): List<String> {
        return (o.first.filter { it in all } + all.filter { it !in o.first }).filter { it !in o.second }
    }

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
        val part = File.createTempFile("profiles-", ".part", root)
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

    companion object {
        const val MAIN = "main"
        const val STARTING = "Starting the dictionary engine…"
        const val NOT_RUNNING = "The dictionary engine is not running."
        private const val MOVED = "moved"
        private const val MAX_MEDIA = 20
        private const val MAX_MEDIA_BYTES = 256 * 1024
        private val NUL = 0.toChar().toString()
        const val MAX_RESULTS = 20
        const val SCAN_LENGTH = 25
        private const val LANGUAGE = """{"language":"ja"}"""
    }
}
