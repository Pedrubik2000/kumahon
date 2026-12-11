package eu.kanade.tachiyomi.data.dictionary

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object OldDictionaries {
    const val MARKER = ".migrated-old"
    private const val LIST = "dictionaries.json"
    private val TYPES = listOf("term", "frequency", "pitch", "kanji")

    fun folderName(title: String): String {
        if (title.isNotEmpty() && title != "." && title != ".." && title.none { it == '/' || it == '\\' || it == '\u0000' }) return title
        var hash = 0x811c9dc5.toInt()
        for (b in title.toByteArray(Charsets.UTF_8)) hash = (hash xor (b.toInt() and 0xff)) * 0x01000193
        return title.map { if (it == '/' || it == '\\' || it == ':' || it == '\u0000') '_' else it }.joinToString("") + " #%08x".format(hash)
    }

    private fun index(dir: File): JSONObject? = runCatching { JSONObject(File(dir, "index.json").readText(Charsets.UTF_8)) }.getOrNull()

    private fun count(index: JSONObject?, present: Boolean, vararg path: String): Long {
        var cur = index
        for (p in path.dropLast(1)) cur = cur?.optJSONObject(p)
        return (cur?.optLong(path.last()) ?: 0).takeIf { it > 0 } ?: if (present) 1 else 0
    }

    private const val FROM = ".kumahon-from"

    private fun size(dir: File): Pair<Int, Long> = dir.walkTopDown().filter { it.isFile }.fold(0 to 0L) { (n, b), f -> n + 1 to b + f.length() }

    private fun move(from: File, to: File, oldName: String) {
        if (from.renameTo(to)) return
        from.copyRecursively(to, true)
        if (size(from) != size(to)) {
            to.deleteRecursively()
            error("the copy of ${from.name} is incomplete")
        }
        File(to, FROM).writeText(oldName)
        check(from.deleteRecursively()) { "could not remove ${from.path}" }
    }

    private fun from(dir: File) = runCatching { File(dir, FROM).readText() }.getOrNull()

    private fun target(own: File, preferred: String, oldName: String): Pair<File, Boolean> {
        val candidates = sequence {
            yield(preferred)
            yield(folderName(oldName))
            var n = 2
            while (true) yield("${folderName(oldName)} ($n)".also { n++ })
        }
        for (name in candidates) {
            val dest = File(own, name)
            if (!dest.exists()) return dest to false
            if (from(dest) == oldName) return dest to true
        }
        error("unreachable")
    }

    private fun entry(dir: File, types: Set<String>, order: List<String>, enabled: Set<String>): JSONObject {
        val idx = index(dir)
        val title = idx?.optString("title")?.takeIf { it.isNotBlank() } ?: dir.name
        val freq = count(idx, "frequency" in types, "counts", "termMeta", "freq") + count(idx, false, "counts", "kanjiMeta", "freq")
        val pitch = count(idx, "pitch" in types, "counts", "termMeta", "pitch") + count(idx, false, "counts", "termMeta", "ipa")
        return JSONObject().put("folder", dir.name).put("title", title).put("lang", idx?.optString("sourceLanguage")?.takeIf { it.isNotBlank() } ?: "ja")
            .put("group", "").put("revision", idx?.optString("revision").orEmpty())
            .put("terms", count(idx, "term" in types || types.isEmpty(), "counts", "terms", "total")).put("freq", freq).put("pitch", pitch)
            .put("kanji", count(idx, "kanji" in types, "counts", "kanji", "total")).put("updatable", idx?.optBoolean("isUpdatable") ?: false)
            .put("enabled", enabled.isEmpty() || title in enabled || dir.name in enabled)
    }

    fun migrate(old: File, own: File, order: List<String>, enabled: Set<String>): Int {
        own.mkdirs()
        if (File(own, MARKER).exists()) return 0
        own.listFiles { f -> f.isDirectory && f.name.startsWith(".migrate-") }?.forEach { stage ->
            val oldName = stage.name.removePrefix(".migrate-")
            val complete = from(stage) == oldName
            if (!complete && TYPES.any { File(old, "$it/$oldName").isDirectory }) {
                stage.deleteRecursively()
            } else {
                val (dest, done) = target(own, folderName(index(stage)?.optString("title")?.takeIf { it.isNotBlank() } ?: oldName), oldName)
                if (done) {
                    stage.deleteRecursively()
                } else {
                    File(stage, FROM).writeText(oldName)
                    stage.renameTo(dest)
                }
                if (complete) TYPES.forEach { File(old, "$it/$oldName").deleteRecursively() }
            }
        }
        val types = HashMap<String, MutableSet<String>>()
        val names = TYPES.flatMap { t -> File(old, t).listFiles { f -> f.isDirectory && !f.name.startsWith(".") }.orEmpty().map { it.name } }.distinct()
        var moved = 0
        for (name in names) {
            val sources = TYPES.map { it to File(old, "$it/$name") }.filter { it.second.isDirectory }
            val src = sources.first().second
            val (dest, done) = target(own, folderName(index(src)?.optString("title")?.takeIf { it.isNotBlank() } ?: name), name)
            if (!done) {
                val stage = File(own, ".migrate-$name")
                stage.deleteRecursively()
                move(src, stage, name)
                File(stage, FROM).writeText(name)
                check(stage.renameTo(dest)) { "could not place ${dest.name}" }
                moved++
            }
            types.getOrPut(dest.name) { linkedSetOf() }.addAll(sources.map { it.first })
            sources.forEach { it.second.deleteRecursively() }
        }
        val list = File(own, LIST)
        val have = runCatching { JSONArray(list.readText(Charsets.UTF_8)) }.getOrNull()?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()
        val listed = have.map { it.optString("folder") }.toSet()
        val fresh = own.listFiles { f -> f.isDirectory && !f.name.startsWith(".") && f.name !in listed && File(f, "index.json").isFile }.orEmpty()
            .map { entry(it, types[it.name].orEmpty(), order, enabled) }
        val all = (have + fresh).sortedBy { e -> order.indexOf(e.optString("title")).takeIf { it >= 0 } ?: order.indexOf(e.optString("folder")).takeIf { it >= 0 } ?: Int.MAX_VALUE }
        val part = File(own, "$LIST.part")
        part.writeText(JSONArray(all).toString(), Charsets.UTF_8)
        Files.move(part.toPath(), list.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        File(own, MARKER).writeText("1")
        return moved
    }
}
