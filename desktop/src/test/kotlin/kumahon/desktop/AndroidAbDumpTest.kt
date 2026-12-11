package kumahon.desktop

import chimahon.HoshiDicts
import chimahon.LookupDump
import org.json.JSONArray
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class AndroidAbDumpTest {
    @TempDir lateinit var tmp: File

    @Test fun desktopLookupsHaveTheSameContentAsTheAndroidDump(): Unit {
        val base = System.getenv("KUMAHON_AB_DIR")?.let { File(it) }
        assumeTrue(base != null && base.isDirectory, "set KUMAHON_AB_DIR to a folder with the zips, zips.txt, words.txt and android\\lookups.json")
        assumeTrue(HoshiLoader.available(), "hoshidicts_jni.dll not built: run desktop\\native\\build.bat")
        HoshiLoader.install(File(System.getProperty("java.io.tmpdir"), "kumahon-native-test"))
        val zips = File(base, "zips.txt").readLines().filter { it.isNotBlank() }
        val words = File(base, "words.txt").readLines().filter { it.isNotBlank() }
        val folders = zips.map { line ->
            val zip = line.removePrefix("freq:")
            val target = File(tmp, "in-${File(zip).nameWithoutExtension}").apply { mkdirs() }
            check(HoshiDicts.importDictionary(File(base, zip).absolutePath, target.absolutePath).success) { zip }
            line.startsWith("freq:") to target.listFiles()!!.first { it.isDirectory }.absolutePath
        }
        val session = HoshiDicts.createLookupObject()
        val desktop = try {
            HoshiDicts.rebuildQuery(session, folders.filter { !it.first }.map { it.second }.toTypedArray(), folders.filter { it.first }.map { it.second }.toTypedArray(), emptyArray(), emptyArray())
            JSONArray(words.map { LookupDump.json(it, HoshiDicts.lookup(session, it, 20, 25).toList()) })
        } finally {
            HoshiDicts.destroyLookupObject(session)
        }
        System.getenv("KUMAHON_AB_OUT")?.let { File(it).writeText(desktop.toString()) }
        val android = File(base, "android/lookups.json")
        assumeTrue(android.isFile, "no android\\lookups.json: pull it from the emulator first")
        val theirs = JSONArray(android.readText())
        for (i in 0 until desktop.length()) {
            fun canonical(a: JSONArray) = a.getJSONObject(i).getJSONArray("results").let { r -> (0 until r.length()).map { canon(r.getJSONObject(it)) }.sorted() }
            assertEquals(canonical(theirs), canonical(desktop), desktop.getJSONObject(i).getString("word"))
        }
    }

    private fun canon(o: org.json.JSONObject): String = o.keySet().sorted().joinToString(",", "{", "}") { k ->
        val v = o.get(k)
        "$k=" + when (v) {
            is org.json.JSONObject -> canon(v)
            is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { i -> v.get(i).let { if (it is org.json.JSONObject) canon(it) else it.toString() } }
            else -> v.toString()
        }
    }
}
