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
    private const val BUILT = "built"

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

    @Volatile private var installedKeys: Set<String> = emptySet()

    fun installed(work: String) = key(work) in installedKeys

    fun chooseChars(chars: List<String>, work: String?): List<String> = if (work != null && installed(work)) emptyList() else chars

    @Volatile private var loaded = false

    fun chooseChars(context: Context, chars: List<String>, work: String?): List<String> {
        if (!loaded) synchronized(this) {
            if (!loaded) {
                installedKeys = installedKeys + prefs(context).getStringSet("installed", emptySet()).orEmpty()
                loaded = true
            }
        }
        return chooseChars(chars, work)
    }

    @Volatile private var changed = false

    private fun announce(context: Context) {
        if (!changed) return
        changed = false
        runCatching { io.github.pedrubik2000.hachidori.Hachidori.get(context).dictionariesChanged() }
            .onFailure { sink(true, "chardict owned refresh failed: ${it.message ?: it}") }
    }

    class Built(@Volatile var keys: Set<String>? = null)

    private val own = Built()

    @Synchronized
    private fun loadBuilt(context: Context) {
        if (own.keys == null) own.keys = prefs(context).getStringSet(BUILT, null)?.toSet()
    }

    private fun saveInstalled(context: Context) {
        prefs(context).edit().putStringSet("installed", installedKeys.toSet()).apply { own.keys?.let { putStringSet(BUILT, it) } }.apply()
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

    fun plan(keys: List<String>, works: List<String>, built: Set<String> = keys.toSet()): Plan {
        val wanted = works.associateBy(::key)
        return Plan(wanted.filterKeys { it !in keys }.values.toList(), keys.filter { it !in wanted && it in built })
    }

    fun importOne(store: Store, zip: File, work: String, built: Built = Built()): Boolean {
        val key = key(work)
        return try {
            val report = store.import(zip, key)
            if (report.optBoolean("success")) {
                synchronized(this) { installedKeys = installedKeys + key; built.keys = built.keys?.plus(key) }
                changed = true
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

    fun removeOne(store: Store, key: String, built: Built = Built()): Boolean = try {
        store.remove(key).also {
            if (it) {
                synchronized(this) { installedKeys = installedKeys - key; built.keys = built.keys?.minus(key) }
                changed = true
            }
            sink(!it, "chardict owned remove $key ${if (it) "ok" else "failed: not removed"}")
        }
    } catch (e: Exception) {
        sink(true, "chardict owned remove $key failed: ${e.message ?: e}")
        false
    }

    data class Outcome(val rebuild: List<String>, val failed: Boolean)

    fun sync(store: Store, works: List<String>, built: Built = Built(), zipOf: (String) -> File?): Outcome {
        val keys = store.keys()
        val mine = synchronized(this) {
            installedKeys = keys.toSet()
            loaded = true
            (built.keys ?: keys.toSet()).intersect(keys.toSet()).also { built.keys = it }
        }
        syncedThisRun = true
        val plan = plan(keys, works, mine)
        var failed = false
        plan.stale.forEach { if (!removeOne(store, it, built)) failed = true }
        val rebuild = ArrayList<String>()
        for (work in plan.missing) {
            val zip = zipOf(work)
            if (zip == null) rebuild += work else if (!importOne(store, zip, work, built)) failed = true
        }
        return Outcome(rebuild, failed)
    }

    private const val DAY = 24L * 3600_000

    fun backoffMs(failures: Int) = DAY shl (failures - 1).coerceIn(0, 4)

    fun due(failures: Int, failedAt: Long, now: Long) = failures <= 0 || now >= failedAt + backoffMs(failures)

    fun due(context: Context, work: String, now: Long = System.currentTimeMillis()): Boolean {
        val p = prefs(context).getString("fail:" + key(work), null)?.split(",") ?: return true
        return due(p.getOrNull(0)?.toIntOrNull() ?: 0, p.getOrNull(1)?.toLongOrNull() ?: 0, now)
    }

    fun failed(context: Context, work: String, now: Long = System.currentTimeMillis()) {
        val k = "fail:" + key(work)
        val n = (prefs(context).getString(k, null)?.split(",")?.getOrNull(0)?.toIntOrNull() ?: 0) + 1
        prefs(context).edit().putString(k, "$n,$now").apply()
    }

    fun succeeded(context: Context, work: String) { prefs(context).edit().remove("fail:" + key(work)).apply() }

    fun markSynced(context: Context) { prefs(context).edit().putLong("syncedAt", CharacterDictionary.builtAt(context)).apply() }

    fun keptZip(context: Context, work: String) = File(File(context.filesDir, "chardict-zips"), CharacterDictionary.dirOf(context, work).name + ".zip")

    fun keepAndImport(context: Context, built: File, work: String): Boolean {
        val kept = keptZip(context, work).also { it.parentFile?.mkdirs() }
        retitle(built, title(work), kept)
        loadBuilt(context)
        return importOne(Hachidori(HachidoriStores.backend(context)), kept, work, own).also { saveInstalled(context); announce(context) }
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("kumahon_chardict_owned", Context.MODE_PRIVATE)

    @Volatile private var syncedThisRun = false

    fun needsSync(context: Context) = !syncedThisRun || prefs(context).getLong("syncedAt", -1) != CharacterDictionary.builtAt(context)

    fun syncAll(context: Context): Outcome {
        val works = if (CharacterDictionary.enabled(context)) CharacterDictionary.works(context).filter { CharacterEntry.workKey(it).isNotEmpty() && CharacterDictionary.dirOf(context, it).isDirectory } else emptyList()
        loadBuilt(context)
        val rebuild = try {
            sync(Hachidori(HachidoriStores.backend(context)), works, own) { work -> keptZip(context, work).takeIf { it.isFile } }
                .also { saveInstalled(context); announce(context) }
        } catch (e: Exception) {
            sink(true, "chardict owned sync failed: ${e.message ?: e}")
            Outcome(emptyList(), true)
        }
        File(context.filesDir, "chardict-zips").listFiles()?.filter { z -> works.none { CharacterDictionary.dirOf(context, it).name + ".zip" == z.name } }?.forEach { it.delete() }
        return rebuild
    }
}
