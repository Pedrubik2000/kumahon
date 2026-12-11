package eu.kanade.tachiyomi.data.dictionary

import chimahon.LookupEngine
import chimahon.LookupResult2
import chimahon.lookup.HachidoriJson
import io.github.pedrubik2000.hachidori.DictionaryBackend
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.withLock

class EngineLookup(
    private val backend: DictionaryBackend,
    private val hosting: Boolean,
    private val pack: () -> Pair<String, String>,
    private val profile: (() -> Pair<List<String>, Set<String>>)? = null,
    private val waitMs: Long = 2000,
) : LookupEngine {
    private val lock = java.util.concurrent.locks.ReentrantLock()

    private inline fun <T> guarded(busy: () -> T, block: () -> T): T {
        if (!lock.tryLock(waitMs, java.util.concurrent.TimeUnit.MILLISECONDS)) return busy()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }

    private var ready = false
    private var loaded: String? = null
    private var seen: Pair<List<String>, Set<String>>? = null

    private class Row(val path: String, val enabled: Boolean, val counts: List<Long>)

    private fun rows(): List<Row> {
        val a = backend.state(null)?.optJSONArray("dictionaries") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }.map { r ->
            Row(r.optString("path"), r.optBoolean("enabled", true), listOf("termCount", "frequencyCount", "pitchCount", "kanjiCount").map { r.optLong(it) })
        }
    }

    private fun project() {
        val state = backend.state(null) ?: return
        val list = state.optJSONArray("dictionaries") ?: return
        val (order, enabled) = profile?.invoke() ?: return
        val next = Projection.next((0 until list.length()).map { list.getJSONObject(it) }, order, enabled) ?: return
        backend.apply(state.put("dictionaries", JSONArray(next)))
    }

    private fun args(vararg a: String) = JSONArray(a.toList()).toString()

    fun invalidate() {
        lock.withLock { loaded = null }
    }

    fun <T> exclusive(block: () -> T): T = lock.withLock {
        if (hosting) for (r in rows()) backend.call("hdw_remove_dict", args(r.path))
        loaded = null
        try {
            block()
        } finally {
            loaded = null
        }
    }

    private fun prepare() {
        val wanted = profile?.invoke()
        if (ready && loaded != null && wanted == seen) return
        if (!ready) {
            check(backend.call("hdw_init_storage", args("0")) == "1") { "engine storage did not start" }
            val (language, transforms) = pack()
            check(backend.call("hdw_language_load", args(language, transforms)) == "1") { "language pack did not load" }
            ready = true
        }
        project()
        val all = rows()
        val on = all.filter { it.enabled }
        val signature = on.joinToString("|") { it.path + it.counts }
        if (signature == loaded) return
        for (r in all) backend.call("hdw_remove_dict", args(r.path))
        for (r in on) r.counts.forEachIndexed { kind, count -> if (count > 0) backend.call("hdw_add_dict", args(r.path, kind.toString(), "0", "0")) }
        loaded = signature
        seen = wanted
    }

    private fun failed(message: String?) = LookupResult2(emptyList(), emptyList(), emptyMap(), message ?: "Lookup failed.")

    override fun lookup(query: String, languageCode: String): LookupResult2 = guarded({ failed(UPDATING) }) { lookupLocked(query, languageCode) }

    private fun lookupLocked(query: String, languageCode: String): LookupResult2 = try {
        if (hosting) prepare()
        val options = if (languageCode.isBlank()) "{}" else JSONObject().put("language", languageCode).toString()
        val json = backend.call("hdw_lookup", args(query, "20", "25", options))
        if (json.startsWith(ERROR)) failed(json.removePrefix(ERROR))
        else if (!hosting && HachidoriJson.count(json) == 0) failed(NONE_LOADED)
        else HachidoriJson.lookup(json, backend.call("hdw_styles", "[]").takeUnless { it.startsWith(ERROR) })
    } catch (e: Exception) {
        failed(e.message)
    }

    override fun kanji(character: String): chimahon.KanjiResult? = guarded({ null }) {
        if (hosting) prepare()
        val json = backend.call("hdw_kanji", args(character))
        if (json.startsWith(ERROR)) null else HachidoriJson.kanji(json)
    }

    override fun mediaFile(dictName: String, path: String): ByteArray? = guarded({ null }) {
        val size = backend.call("hdw_media", args(dictName, path)).toIntOrNull() ?: 0
        if (size > 0) backend.call("hdw_media_data", "[]").toByteArray(Charsets.ISO_8859_1) else null
    }

    companion object {
        const val ERROR = "!native-error:"
        const val UPDATING = "Updating dictionaries…"
        const val NONE_LOADED = "kumapie has no dictionaries loaded yet: open kumapie once."
    }
}

object Projection {
    private fun name(r: JSONObject) = r.optString("path").removePrefix("/dicts/")

    fun next(rows: List<JSONObject>, order: List<String>, enabled: Set<String>): List<JSONObject>? {
        val byName = rows.associateBy(::name)
        val full = (order.filter { it in byName } + byName.keys.filter { it !in order }).distinct()
        val out = full.map { n -> JSONObject(byName.getValue(n).toString()).put("enabled", enabled.isEmpty() || n in enabled) }
        if (out.none { it.optBoolean("enabled") }) return null
        val same = out.size == rows.size && out.indices.all { out[it].optString("path") == rows[it].optString("path") && out[it].optBoolean("enabled") == rows[it].optBoolean("enabled", true) }
        return if (same) null else out
    }
}

object EngineImport {
    private fun folders(backend: DictionaryBackend): Set<String> =
        runCatching { JSONArray(backend.fs("readdir", "/dicts", "", "").removePrefix("ok:")) }.getOrNull()
            ?.let { a -> (0 until a.length()).map { a.getString(it) }.filter { !it.startsWith(".") && it != "dictionaries.json" }.toSet() }.orEmpty()

    fun import(backend: DictionaryBackend, zip: File): JSONObject {
        val before = folders(backend)
        val stage = "import-${System.nanoTime()}.zip"
        zip.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            var first = true
            while (true) {
                val n = input.read(buffer)
                if (n <= 0) break
                check(backend.fs("put", "/$stage", String(buffer, 0, n, Charsets.ISO_8859_1), if (first) "" else "1").startsWith("ok:")) { "could not stage ${zip.name}" }
                first = false
            }
        }
        val report = try {
            JSONObject(backend.call("hdw_import", JSONArray(listOf("/$stage", "/dicts", "0")).toString()))
        } finally {
            backend.fs("unlink", "/$stage", "", "")
        }
        require(report.optBoolean("success")) { report.optString("error").ifBlank { report.optString("title").ifBlank { "Import failed" } } }
        val title = report.getString("title")
        val state = backend.state(null) ?: JSONObject().put("schemaVersion", 1).put("revision", -1).put("groups", JSONArray())
        val rows = state.optJSONArray("dictionaries") ?: JSONArray()
        val listed = (0 until rows.length()).map { rows.getJSONObject(it) }
        val folder = (folders(backend) - before).firstOrNull()
            ?: listed.firstOrNull { it.optString("title") == title }?.optString("path")?.removePrefix("/dicts/")
            ?: error("Imported, but \"$title\" is not in the dictionary list.")
        val fresh = JSONObject().put("path", "/dicts/$folder").put("title", title).put("language", "ja").put("revision", "")
            .put("termCount", report.optLong("termCount")).put("frequencyCount", report.optLong("frequencyCount"))
            .put("pitchCount", report.optLong("pitchCount")).put("kanjiCount", report.optLong("kanjiCount")).put("isUpdatable", false).put("enabled", true)
        checkNotNull(backend.apply(state.put("dictionaries", JSONArray(listed.filter { it.optString("path") != "/dicts/$folder" } + fresh)))) { "the dictionary list was not saved" }
        return report.put("folder", folder)
    }

    private fun wipe(backend: DictionaryBackend, path: String) {
        val kids = runCatching { JSONArray(backend.fs("readdir", path, "", "").removePrefix("ok:")) }.getOrNull()
        if (kids != null) for (i in 0 until kids.length()) wipe(backend, "$path/${kids.getString(i)}")
        if (!backend.fs("unlink", path, "", "").startsWith("ok:")) backend.fs("rmdir", path, "", "")
    }

    fun remove(backend: DictionaryBackend, folder: String) {
        backend.call("hdw_remove_dict", JSONArray(listOf("/dicts/$folder")).toString())
        val state = backend.state(null)
        val rows = state?.optJSONArray("dictionaries")
        if (state != null && rows != null) {
            checkNotNull(backend.apply(state.put("dictionaries", JSONArray((0 until rows.length()).map { rows.getJSONObject(it) }.filter { it.optString("path") != "/dicts/$folder" })))) { "the dictionary list was not saved" }
        }
        wipe(backend, "/dicts/$folder")
    }
}
