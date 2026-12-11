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

class DictionaryStore(private val root: File, private val host: EngineHost, legacy: File? = null) : LookupSource {

    private val orderFile = File(root, "profiles.json")

    @Volatile var onSync: () -> Unit = {}

    @Volatile private var dirty = true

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

    fun moved(): Boolean = File(root, MOVED).exists()

    fun hosting() = host.engine?.hosting == true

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
        val counts get() = listOf("termCount", "frequencyCount", "pitchCount", "kanjiCount").map { json.optLong(it) }
        val types get() = listOf("term", "frequency", "pitch", "kanji").filterIndexed { i, _ -> counts[i] > 0 }
    }

    private fun installed(): List<Row> {
        val st = try { engine().client.state(null) } catch (e: EngineDown) { throw e } catch (e: java.io.IOException) { throw EngineDown(NOT_RUNNING) } ?: return emptyList()
        val a = st.optJSONArray("dictionaries") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }.map { Row(it.optString("path").removePrefix("/dicts/"), it) }
    }

    @Synchronized
    fun import(zip: File): String {
        check(hosting()) { NOT_HOSTING }
        val c = engine().client
        unload()
        val before = folders(c)
        val stage = "import-${System.nanoTime()}.zip"
        c.stage(zip, stage)
        val report = try { JSONObject(c.call("hdw_import", "/$stage", "/dicts", "0")) } finally { runCatching { c.fs("unlink", "/$stage") } }
        require(report.optBoolean("success")) { report.optString("error").ifBlank { report.optString("title").ifBlank { "Import failed" } } }
        val title = report.getString("title")
        val listed = folders(c)
        val folder = (listed - before).firstOrNull() ?: installed().firstOrNull { it.title == title }?.name ?: listed.firstOrNull { it == title }
            ?: error("Imported, but \"$title\" is not in the dictionary list.")
        val st = c.state(null) ?: JSONObject().put("schemaVersion", 1).put("revision", -1).put("groups", JSONArray())
        val rows = st.optJSONArray("dictionaries") ?: JSONArray()
        val fresh = JSONObject().put("path", "/dicts/$folder").put("title", title).put("language", "ja").put("revision", "")
            .put("termCount", report.optLong("termCount")).put("frequencyCount", report.optLong("frequencyCount"))
            .put("pitchCount", report.optLong("pitchCount")).put("kanjiCount", report.optLong("kanjiCount")).put("isUpdatable", false).put("enabled", true)
        val keep = (0 until rows.length()).map { rows.getJSONObject(it) }.filter { it.optString("path") != "/dicts/$folder" }
        c.apply(st.put("dictionaries", JSONArray(keep + fresh)))
        val (order, disabled) = readOrder()
        writeOrder(if (folder in order) order else order + folder, disabled - folder)
        File(root, MOVED).delete()
        return folder
    }

    private fun folders(c: HdClient): Set<String> = c.fs("readdir", "/dicts").removePrefix("ok:").let { runCatching { JSONArray(it) }.getOrNull() }
        ?.let { a -> (0 until a.length()).map { a.getString(it) }.filter { !it.startsWith(".") && it != "dictionaries.json" }.toSet() }.orEmpty()

    private fun unload() {
        val c = engine().client
        for (r in installed()) c.call("hdw_remove_dict", "/dicts/${r.name}")
        loaded = null
        dirty = true
    }

    private fun wipe(c: HdClient, path: String) {
        val kids = c.fs("readdir", path).removePrefix("ok:").let { runCatching { JSONArray(it) }.getOrNull() }
        if (kids != null) for (i in 0 until kids.length()) wipe(c, "$path/${kids.getString(i)}")
        if (!c.fs("unlink", path).startsWith("ok:")) c.fs("rmdir", path)
    }

    @Synchronized
    fun remove(name: String) {
        check(hosting()) { NOT_HOSTING }
        val c = engine().client
        unload()
        val st = c.state(null)
        if (st != null) {
            val rows = st.optJSONArray("dictionaries") ?: JSONArray()
            c.apply(st.put("dictionaries", JSONArray((0 until rows.length()).map { rows.getJSONObject(it) }.filter { it.optString("path") != "/dicts/$name" })))
        }
        wipe(c, "/dicts/$name")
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

    override fun loadMedia(query: String, results: List<LookupResult>) = emptyMap<String, String>()

    override suspend fun checkExisting(expressions: List<String>) = emptySet<String>()

    @Synchronized
    override fun lookup(query: String): LookupResult2 {
        val e = host.engine ?: return LookupResult2(emptyList(), emptyList(), emptyMap(), if (host.ready) NOT_RUNNING.also { host.retry() } else STARTING)
        val c = e.client
        return try {
            if (e.hosting) prepare(c)
            HachidoriJson.lookup(c.call("hdw_lookup", query, MAX_RESULTS.toString(), SCAN_LENGTH.toString(), LANGUAGE), c.call("hdw_styles"))
        } catch (x: java.io.IOException) {
            host.retry()
            LookupResult2(emptyList(), emptyList(), emptyMap(), NOT_RUNNING)
        } catch (x: Exception) {
            LookupResult2(emptyList(), emptyList(), emptyMap(), x.message ?: x.toString())
        }
    }

    private fun prepare(c: HdClient) {
        if (!dirty && loaded?.first == c) return
        if (engineReady != c) {
            check(c.call("hdw_init_storage", "0") == "1") { "engine storage did not start" }
            val (language, transforms) = HachidoriHost.language("ja")
            check(c.call("hdw_language_load", language, transforms) == "1") { "language pack did not load" }
            engineReady = c
        }
        val rows = installed().associateBy { it.name }
        val names = ordered(readOrder()).filter { it in rows }
        val signature = names.joinToString("|") { n -> n + rows.getValue(n).counts }
        if (loaded?.first != c || loaded?.second != signature) {
            for (r in rows.values) c.call("hdw_remove_dict", "/dicts/${r.name}")
            for (n in names) rows.getValue(n).counts.forEachIndexed { kind, count -> if (count > 0) c.call("hdw_add_dict", "/dicts/$n", kind.toString(), "0", "0") }
            loaded = c to signature
        }
        dirty = false
    }

    fun close() {
        dirty = true
    }

    private fun ordered(o: Pair<List<String>, Set<String>>): List<String> {
        val all = installed().map { it.name }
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
        dirty = true
        project()
    }

    private fun project() {
        if (!hosting()) return
        val c = engine().client
        run {
            val st = c.state(null) ?: return
            val rows = st.optJSONArray("dictionaries") ?: return
            val byName = (0 until rows.length()).map { rows.getJSONObject(it) }.associateBy { it.optString("path").removePrefix("/dicts/") }
            val (order, disabled) = readOrder()
            val full = order.filter { it in byName } + byName.keys.filter { it !in order }
            val next = full.distinct().map { n -> byName.getValue(n).put("enabled", n !in disabled) }
            val same = next.map { it.optString("path") } == (0 until rows.length()).map { rows.getJSONObject(it).optString("path") }
            if (!same || next.any { n -> n.optBoolean("enabled") != (n.optString("path").removePrefix("/dicts/") !in disabled) }) c.apply(st.put("dictionaries", JSONArray(next)))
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
        const val NOT_HOSTING = "Another app keeps your dictionaries. Add or remove them there."
        private const val MOVED = "moved"
        const val MAX_RESULTS = 20
        const val SCAN_LENGTH = 25
        private const val LANGUAGE = """{"language":"ja"}"""

        @Volatile private var loaded: Pair<HdClient, String>? = null
        @Volatile private var engineReady: HdClient? = null
    }
}
