package eu.kanade.tachiyomi.data.dictionary

import android.content.Context
import android.util.Log
import chimahon.chardict.CharacterDictionary
import chimahon.chardict.CharacterEntry
import io.github.pedrubik2000.hachidori.DictionaryBackend
import io.github.pedrubik2000.hachidori.OwnedDictionaries
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

object OwnedChars {
    const val OWNER = "app.kumahon"
    private const val HIDDEN = "kumapie series characters · al:"

    @Volatile var sink: (warn: Boolean, line: String) -> Unit = { warn, line -> if (warn) Log.w("kumahon", line) else Log.i("kumahon", line) }

    interface Store {
        fun keys(): List<String>
        fun import(zip: File, key: String): JSONObject
        fun remove(key: String): Boolean
    }

    class Hachidori(private val backend: DictionaryBackend) : Store {
        override fun keys() = OwnedDictionaries.keys(backend, OWNER)
        override fun import(zip: File, key: String) = OwnedDictionaries.import(backend, zip, OWNER, key)
        override fun remove(key: String) = OwnedDictionaries.remove(backend, OWNER, key)
    }

    fun key(work: String) = "chars:" + CharacterEntry.workKey(work)

    fun title(work: String): String {
        val t = "${work.trim()} · characters"
        return if (t.startsWith(HIDDEN)) "kumahon · $t" else t
    }

    fun retitle(zip: File, title: String, out: File) {
        ZipFile(zip).use { z ->
            ZipOutputStream(out.outputStream()).use { o ->
                for (e in z.entries()) {
                    o.putNextEntry(ZipEntry(e.name))
                    val bytes = z.getInputStream(e).readBytes()
                    o.write(if (e.name == "index.json") JSONObject(bytes.toString(Charsets.UTF_8)).put("title", title).toString().toByteArray(Charsets.UTF_8) else bytes)
                    o.closeEntry()
                }
            }
        }
    }

    data class Plan(val missing: List<String>, val stale: List<String>)

    fun plan(keys: List<String>, works: List<String>): Plan {
        val wanted = works.associateBy(::key)
        return Plan(wanted.filterKeys { it !in keys }.values.toList(), keys.filter { it !in wanted })
    }

    fun importOne(store: Store, zip: File, work: String): Boolean {
        val key = key(work)
        return try {
            val report = store.import(zip, key)
            if (report.optBoolean("success")) {
                sink(false, "chardict owned import $key ok")
                true
            } else {
                sink(true, "chardict owned import $key failed: ${report.optString("error").ifBlank { "unknown" }}")
                false
            }
        } catch (e: Exception) {
            sink(true, "chardict owned import $key failed: ${e.message ?: e}")
            false
        }
    }

    fun removeOne(store: Store, key: String): Boolean = try {
        store.remove(key).also { sink(!it, "chardict owned remove $key ${if (it) "ok" else "failed: not removed"}") }
    } catch (e: Exception) {
        sink(true, "chardict owned remove $key failed: ${e.message ?: e}")
        false
    }

    fun sync(store: Store, works: List<String>, zipOf: (String) -> File?): List<String> {
        val plan = plan(store.keys(), works)
        plan.stale.forEach { removeOne(store, it) }
        val rebuild = ArrayList<String>()
        for (work in plan.missing) {
            val zip = zipOf(work)
            if (zip == null) rebuild += work else importOne(store, zip, work)
        }
        return rebuild
    }

    fun keptZip(context: Context, work: String) = File(File(context.filesDir, "chardict-zips"), CharacterDictionary.dirOf(context, work).name + ".zip")

    fun keepAndImport(context: Context, built: File, work: String): Boolean {
        val kept = keptZip(context, work).also { it.parentFile?.mkdirs() }
        retitle(built, title(work), kept)
        return importOne(Hachidori(HachidoriStores.backend(context)), kept, work)
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("kumahon_chardict_owned", Context.MODE_PRIVATE)

    fun needsSync(context: Context) = prefs(context).getLong("syncedAt", -1) != CharacterDictionary.builtAt(context)

    fun syncAll(context: Context): List<String> {
        val works = if (CharacterDictionary.enabled(context)) CharacterDictionary.works(context).filter { CharacterEntry.workKey(it).isNotEmpty() && CharacterDictionary.dirOf(context, it).isDirectory } else emptyList()
        val rebuild = try {
            sync(Hachidori(HachidoriStores.backend(context)), works) { work -> keptZip(context, work).takeIf { it.isFile } }
                .also { prefs(context).edit().putLong("syncedAt", CharacterDictionary.builtAt(context)).apply() }
        } catch (e: Exception) {
            sink(true, "chardict owned sync failed: ${e.message ?: e}")
            emptyList()
        }
        File(context.filesDir, "chardict-zips").listFiles()?.filter { z -> works.none { CharacterDictionary.dirOf(context, it).name + ".zip" == z.name } }?.forEach { it.delete() }
        return rebuild
    }
}
