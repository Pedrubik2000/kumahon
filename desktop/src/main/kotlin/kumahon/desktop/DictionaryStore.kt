package kumahon.desktop

import chimahon.DictionaryLayout
import chimahon.DictionaryPaths
import chimahon.HoshiDicts
import chimahon.LookupResult
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files

class DictionaryStore(private val root: File) {
    private var session: Long? = null
    private var configured = DictionaryPaths()
    private val orderFile = File(root, "order.json")

    @Synchronized
    fun import(zip: File): String {
        closeSession()
        root.mkdirs()
        val tmp = Files.createTempDirectory(root.toPath(), ".import").toFile()
        try {
            val r = HoshiDicts.importDictionary(zip.absolutePath, tmp.absolutePath)
            require(r.success) { r.title }
            val built = tmp.listFiles()!!.first { it.isDirectory }
            val title = r.title.ifBlank { built.name }
            val types = listOf("term" to r.termCount, "frequency" to r.freqCount, "pitch" to r.pitchCount, "kanji" to r.kanjiCount).filter { it.second > 0 }
            require(types.isNotEmpty()) { "Dictionary has no recognizable entries" }
            for ((type, _) in types) {
                val dest = File(File(root, type), title)
                dest.deleteRecursively()
                built.copyRecursively(dest, overwrite = true)
            }
            val (order, enabled) = readOrder()
            if (title !in order) writeOrder(order + title, if (enabled.isNotEmpty()) enabled + title else enabled)
            return title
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

    @Synchronized
    fun lookup(text: String): List<LookupResult> {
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

    private fun readOrder(): Pair<List<String>, Set<String>> {
        if (!orderFile.exists()) return emptyList<String>() to emptySet()
        val j = JSONObject(orderFile.readText())
        fun strings(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }
        return strings(j.optJSONArray("dictionaryOrder")) to strings(j.optJSONArray("enabledDictionaries")).toSet()
    }

    private fun writeOrder(order: List<String>, enabled: Set<String>) {
        root.mkdirs()
        orderFile.writeText(JSONObject().put("dictionaryOrder", JSONArray(order)).put("enabledDictionaries", JSONArray(enabled.toList())).toString())
    }

    companion object {
        const val MAX_RESULTS = 20
        const val SCAN_LENGTH = 25
    }
}
