package eu.kanade.tachiyomi.ui.dictionary

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import chimahon.HoshiDicts
import chimahon.LookupDump
import org.json.JSONArray
import java.io.File
import kotlin.concurrent.thread

class DictAbDebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        thread {
            val out = File(context.getExternalFilesDir(null), "dictab")
            var session = 0L
            try {
                val base = File(context.getExternalFilesDir(null), "dictab-in")
                val zips = File(base, "zips.txt").readLines().filter { it.isNotBlank() }
                val words = File(base, "words.txt").readLines().filter { it.isNotBlank() }
                out.deleteRecursively()
                out.mkdirs()
                val folders = zips.map { zip ->
                    val target = File(out, "in-${File(zip).nameWithoutExtension}").apply { mkdirs() }
                    check(HoshiDicts.importDictionary(File(base, zip).absolutePath, target.absolutePath).success) { zip }
                    target.listFiles()!!.first { it.isDirectory }.absolutePath
                }
                session = HoshiDicts.createLookupObject()
                HoshiDicts.rebuildQuery(session, folders.toTypedArray(), emptyArray(), emptyArray(), emptyArray())
                File(out, "lookups.json").writeText(JSONArray(words.map { LookupDump.json(it, HoshiDicts.lookup(session, it, 20, 25).toList()) }).toString())
                File(out, "DONE").writeText("ok")
            } catch (e: Throwable) {
                out.mkdirs()
                File(out, "DONE").writeText("error: $e")
            } finally {
                if (session != 0L) HoshiDicts.destroyLookupObject(session)
                pending.finish()
            }
        }
    }
}
