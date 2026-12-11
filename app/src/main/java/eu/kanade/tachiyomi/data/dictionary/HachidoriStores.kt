package eu.kanade.tachiyomi.data.dictionary

import android.content.Context
import com.canopus.chimareader.data.FontManager
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.ProgressListener
import eu.kanade.tachiyomi.ui.dictionary.DictionaryPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import eu.kanade.tachiyomi.ui.reader.HachidoriMode
import io.github.pedrubik2000.hachidori.DictionaryBackend
import io.github.pedrubik2000.hachidori.LocalBackend
import org.json.JSONArray
import java.io.File

object HachidoriStores {
    enum class Owner { KUMAPIE, OWN }

    const val READ_ONLY = "kumapie keeps your dictionaries: change them there."

    fun freeLabel(bytes: Long) = if (bytes >= 1_000_000_000) "Free %.1f GB (old dictionaries)".format(bytes / 1e9) else "Free ${maxOf(1, bytes / 1_000_000)} MB (old dictionaries)"

    class OwnerCache(private val probe: () -> Boolean) {
        @Volatile private var value: Boolean? = null
        fun get(): Boolean = value ?: probe().also { value = it }
        fun invalidate() { value = null }
    }

    private var cache: OwnerCache? = null
    private var watching = false

    fun owner(kumapieInstalled: Boolean) = if (kumapieInstalled) Owner.KUMAPIE else Owner.OWN

    @Synchronized
    fun owner(context: Context): Owner {
        val c = cache ?: OwnerCache { HachidoriMode.storeInstalled(context) }.also { cache = it }
        if (!watching) {
            watching = true
            val filter = android.content.IntentFilter().apply {
                addAction(android.content.Intent.ACTION_PACKAGE_ADDED)
                addAction(android.content.Intent.ACTION_PACKAGE_REMOVED)
                addAction(android.content.Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            }
            context.applicationContext.registerReceiver(object : android.content.BroadcastReceiver() {
                override fun onReceive(c2: Context, intent: android.content.Intent) { cache?.invalidate() }
            }, filter)
        }
        return owner(c.get())
    }

    fun readOnly(owner: Owner) = owner == Owner.KUMAPIE

    fun canFreeOld(owner: Owner, oldBytes: Long) = owner == Owner.KUMAPIE && oldBytes > 0

    fun ownDir(files: File) = File(files, "hachidori")

    fun oldDir(files: File) = File(files, "dictionaries")

    fun bytes(dir: File): Long = if (!dir.exists()) 0 else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun files(context: Context): File = context.getExternalFilesDir(null) ?: context.filesDir

    fun backend(context: Context): DictionaryBackend {
        if (owner(context) == Owner.KUMAPIE) return checkNotNull(HachidoriMode.get(context).backend)
        migrate(context)
        return LocalBackend.get(context, ownDir(files(context)))
    }

    @Synchronized
    private fun migrate(context: Context) {
        val (order, enabled) = activeProfile()
        OldDictionaries.migrate(oldDir(files(context)), ownDir(files(context)), order, enabled)
    }

    fun oldBytes(context: Context) = bytes(oldDir(files(context)))

    fun canFreeOld(context: Context) = canFreeOld(owner(context), oldBytes(context))

    fun freeOld(context: Context): Boolean {
        if (!canFreeOld(context)) return false
        return oldDir(files(context)).deleteRecursively()
    }

    private var cached: Triple<DictionaryBackend, Boolean, EngineLookup>? = null

    @Synchronized
    fun lookupEngine(context: Context): EngineLookup {
        val hosting = owner(context) == Owner.OWN
        val backend = backend(context)
        return cached?.takeIf { it.first === backend && it.second == hosting }?.third
            ?: EngineLookup(backend, hosting, { pack(context) }, ::activeProfile).also { cached = Triple(backend, hosting, it) }
    }

    class Lookup(private val context: Context) : chimahon.LookupEngine {
        override fun lookup(query: String, languageCode: String) = lookupEngine(context).lookup(query, languageCode)
        override fun mediaFile(dictName: String, path: String) = lookupEngine(context).mediaFile(dictName, path)
        override fun kanji(character: String) = lookupEngine(context).kanji(character)
    }

    private fun activeProfile(): Pair<List<String>, Set<String>> =
        runCatching { Injekt.get<DictionaryPreferences>().profileStore.getActiveProfile() }.getOrNull()?.let { it.dictionaryOrder to it.enabledDictionaries } ?: (emptyList<String>() to emptySet())

    private fun pack(context: Context): Pair<String, String> {
        fun text(name: String) = context.assets.open("hachidori/ja/$name").use { it.readBytes().toString(Charsets.UTF_8) }
        return text("language.json") to text("transforms.json")
    }

    data class Row(val name: String, val title: String, val types: List<String>)

    fun listing(context: Context): List<Row> {
        val a = backend(context).state(null)?.optJSONArray("dictionaries") ?: JSONArray()
        return (0 until a.length()).map { a.getJSONObject(it) }.map { r ->
            val counts = listOf("termCount", "frequencyCount", "pitchCount", "kanjiCount").map { r.optLong(it) }
            Row(r.optString("path").removePrefix("/dicts/"), r.optString("title"), listOf("term", "frequency", "pitch", "kanji").filterIndexed { i, _ -> counts[i] > 0 })
        }
    }

    const val UPDATES_THERE = "kumapie keeps your dictionaries: update them there."

    fun ownDir(context: Context) = ownDir(files(context))

    data class Imported(val title: String, val folder: String)

    suspend fun importZip(context: Context, zip: File): Imported {
        check(owner(context) == Owner.OWN) { READ_ONLY }
        val backend = backend(context)
        val report = lookupEngine(context).exclusive { EngineImport.import(backend, zip) }
        val folder = report.getString("folder")
        Injekt.get<DictionaryPreferences>().profileStore.edit {
            copy(
                dictionaryOrder = if (folder in dictionaryOrder) dictionaryOrder else dictionaryOrder + folder,
                enabledDictionaries = if (enabledDictionaries.isNotEmpty()) enabledDictionaries + folder else enabledDictionaries,
            )
        }
        if (report.optLong("kanjiCount") > 0 && !FontManager.hasKanjiStrokeFont(context)) kanjiFont(context)
        return Imported(report.getString("title"), folder)
    }

    fun forget(p: chimahon.anki.AnkiProfile, folder: String) =
        p.copy(dictionaryOrder = p.dictionaryOrder - folder, enabledDictionaries = p.enabledDictionaries - folder, dictionaryDisplayModes = p.dictionaryDisplayModes - folder)

    fun deleteWith(remove: () -> Unit, afterwards: (String) -> Unit, folder: String) {
        remove()
        afterwards(folder)
    }

    fun delete(context: Context, folder: String) {
        val store = Injekt.get<DictionaryPreferences>().profileStore
        deleteWith({ remove(context, folder) }, { f -> store.edit { forget(this, f) } }, folder)
    }

    fun remove(context: Context, folder: String) {
        check(owner(context) == Owner.OWN) { READ_ONLY }
        val backend = backend(context)
        lookupEngine(context).exclusive { EngineImport.remove(backend, folder) }
    }

    private suspend fun kanjiFont(context: Context) {
        try {
            Injekt.get<NetworkHelper>().downloadFileWithResume(
                url = FontManager.KANJI_STROKE_FONT_URL,
                outputFile = FontManager.getKanjiStrokeFontFile(context),
                progressListener = object : ProgressListener {
                    override fun update(bytesRead: Long, contentLength: Long, done: Boolean) {}
                },
            )
        } catch (e: Exception) {
            android.util.Log.e("HachidoriStores", "kanji stroke font download failed", e)
        }
    }
}
