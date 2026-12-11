package kumahon.desktop

import chimahon.HoshiDicts
import chimahon.LookupDump
import org.json.JSONArray
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File

class AndroidAbDumpTest {
    @Test fun dumpsTheSameLookupsTheAndroidReceiverDumps(): Unit {
        val base = System.getenv("KUMAHON_AB_DIR")?.let { File(it) }
        assumeTrue(base != null && base.isDirectory, "set KUMAHON_AB_DIR to a folder with the zips and words.txt")
        assumeTrue(HoshiLoader.available(), "hoshidicts_jni.dll not built: run desktop\native\build.bat")
        HoshiLoader.install(File(System.getProperty("java.io.tmpdir"), "kumahon-native-test"))
        val out = File(base, "desktop").apply { deleteRecursively(); mkdirs() }
        val zips = File(base, "zips.txt").readLines().filter { it.isNotBlank() }
        val words = File(base, "words.txt").readLines().filter { it.isNotBlank() }
        val folders = zips.map { zip ->
            val target = File(out, "in-${File(zip).nameWithoutExtension}").apply { mkdirs() }
            check(HoshiDicts.importDictionary(File(base, zip).absolutePath, target.absolutePath).success) { zip }
            target.listFiles()!!.first { it.isDirectory }.absolutePath
        }
        val session = HoshiDicts.createLookupObject()
        try {
            HoshiDicts.rebuildQuery(session, folders.toTypedArray(), emptyArray(), emptyArray(), emptyArray())
            File(out, "lookups.json").writeText(JSONArray(words.map { LookupDump.json(it, HoshiDicts.lookup(session, it, 20, 25).toList()) }).toString())
        } finally {
            HoshiDicts.destroyLookupObject(session)
        }
    }
}
