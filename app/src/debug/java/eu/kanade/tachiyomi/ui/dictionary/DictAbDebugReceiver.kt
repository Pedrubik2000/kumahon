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
        val base = File(context.getExternalFilesDir(null), "dictab-in")
        val zips = File(base, "zips.txt").readLines().filter { it.isNotBlank() }
        val words = File(base, "words.txt").readLines().filter { it.isNotBlank() }
        val pending = goAsync()
        thread {
            try {
                val out = File(context.getExternalFilesDir(null), "dictab").apply { deleteRecursively(); mkdirs() }
                val folders = zips.map { zip ->
                    val target = File(out, "in-${File(zip).nameWithoutExtension}").apply { mkdirs() }
                    check(HoshiDicts.importDictionary(File(base, zip).absolutePath, target.absolutePath).success) { zip }
                    target.listFiles()!!.first { it.isDirectory }.absolutePath
                }
                val session = HoshiDicts.createLookupObject()
                HoshiDicts.rebuildQuery(session, folders.toTypedArray(), emptyArray(), emptyArray(), emptyArray())
                val all = JSONArray(words.map { LookupDump.json(it, HoshiDicts.lookup(session, it, 20, 25).toList()) })
                HoshiDicts.destroyLookupObject(session)
                File(out, "lookups.json").writeText(all.toString())
                File(out, "DONE").writeText("ok")
            } finally {
                pending.finish()
            }
        }
    }
}
