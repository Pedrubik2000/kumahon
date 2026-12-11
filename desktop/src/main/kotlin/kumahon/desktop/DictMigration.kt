package kumahon.desktop

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object DictMigration {
    private const val LIST = "dictionaries.json"
    private const val FROM = ".kumahon-from"
    private const val MIGRATING = ".kumahon-migrating"

    private fun folders(dir: File) = dir.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }.orEmpty().toList()

    private fun entries(dir: File): List<JSONObject> = runCatching { JSONArray(File(dir, LIST).readText(Charsets.UTF_8)) }.getOrNull()
        ?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()

    fun hasDictionaries(dir: File) = folders(dir).isNotEmpty() || entries(dir).isNotEmpty()

    private fun size(dir: File): Pair<Int, Long> = dir.walkTopDown().filter { it.isFile }.fold(0 to 0L) { (n, b), f -> n + 1 to b + f.length() }

    private fun from(dir: File) = runCatching { File(dir, FROM).readText() }.getOrNull()

    private fun move(src: File, stage: File, name: String) {
        if (src.renameTo(stage)) return
        src.copyRecursively(stage, true)
        if (size(src) != size(stage)) {
            stage.deleteRecursively()
            error("the copy of $name is incomplete")
        }
        File(stage, FROM).writeText(name)
        check(src.deleteRecursively()) { "could not remove ${src.path}" }
    }

    fun migrate(old: File, new: File): Int {
        if (!old.isDirectory) return 0
        val marker = File(new, MIGRATING)
        if (!marker.exists()) {
            if (!hasDictionaries(old) || hasDictionaries(new)) return 0
            new.mkdirs()
            marker.writeText("1")
        }
        new.listFiles { f -> f.isDirectory && f.name.startsWith(".migrate-") }?.forEach { stage ->
            val name = stage.name.removePrefix(".migrate-")
            val complete = from(stage) == name
            if (!complete && File(old, name).isDirectory) {
                stage.deleteRecursively()
            } else {
                val dest = File(new, name)
                if (dest.exists()) stage.deleteRecursively() else stage.renameTo(dest)
                if (complete) File(old, name).deleteRecursively()
            }
        }
        var moved = 0
        for (dir in folders(old)) {
            val dest = File(new, dir.name)
            if (dest.exists()) {
                if (from(dest) == dir.name) dir.deleteRecursively()
                continue
            }
            val stage = File(new, ".migrate-${dir.name}")
            stage.deleteRecursively()
            move(dir, stage, dir.name)
            File(stage, FROM).writeText(dir.name)
            check(stage.renameTo(dest)) { "could not place ${dir.name}" }
            moved++
        }
        val have = entries(new)
        val listed = have.map { it.optString("folder") }.toSet()
        val merged = have + entries(old).filter { it.optString("folder") !in listed && File(new, it.optString("folder")).isDirectory }
        val part = File(new, "$LIST.part")
        part.writeText(JSONArray(merged).toString(), Charsets.UTF_8)
        Files.move(part.toPath(), File(new, LIST).toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        File(old, LIST).delete()
        marker.delete()
        return moved
    }
}
