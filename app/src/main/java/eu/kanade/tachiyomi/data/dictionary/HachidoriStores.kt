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
    const val FREE_LABEL = "Free 1.9 GB (old dictionaries)"

    fun owner(kumapieInstalled: Boolean) = if (kumapieInstalled) Owner.KUMAPIE else Owner.OWN

    fun owner(context: Context) = owner(HachidoriMode.storeInstalled(context))

    fun readOnly(owner: Owner) = owner == Owner.KUMAPIE

    fun canFreeOld(owner: Owner, oldBytes: Long) = owner == Owner.KUMAPIE && oldBytes > 0

    fun ownDir(files: File) = File(files, "hachidori")

    fun oldDir(files: File) = File(files, "dictionaries")

    fun bytes(dir: File): Long = if (!dir.exists()) 0 else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun files(context: Context): File = context.getExternalFilesDir(null) ?: context.filesDir

    fun backend(context: Context): DictionaryBackend =
        if (owner(context) == Owner.KUMAPIE) checkNotNull(HachidoriMode.get(context).backend) else LocalBackend.get(context, ownDir(files(context)))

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

    suspend fun importZip(context: Context, zip: File): String {
        check(owner(context) == Owner.OWN) { READ_ONLY }
        val report = EngineImport.import(backend(context), zip)
        lookupEngine(context).invalidate()
        val title = report.getString("title")
        runCatching {
            Injekt.get<DictionaryPreferences>().profileStore.edit {
                copy(
                    dictionaryOrder = if (title in dictionaryOrder) dictionaryOrder else dictionaryOrder + title,
                    enabledDictionaries = if (enabledDictionaries.isNotEmpty()) enabledDictionaries + title else enabledDictionaries,
                )
            }
        }
        if (report.optLong("kanjiCount") > 0 && !FontManager.hasKanjiStrokeFont(context)) kanjiFont(context)
        return title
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
