package eu.kanade.tachiyomi.ui.reader

import android.content.Context
import android.util.Log
import io.github.pedrubik2000.hachidori.AnkiTarget
import io.github.pedrubik2000.hachidori.Hachidori
import io.github.pedrubik2000.hachidori.RemoteBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

object HachidoriMode {
    private const val STORE = "io.github.pedrubik2000.kumapie.mobile.hstore"
    private const val ZIP = "https://github.com/Pedrubik2000/hachidori/releases/download/android-0.5.5/hachidori-android-0.5.5.zip"
    private const val SHA = "a2d2b0fa6a2705c8a62c426fa4670d95ae84a7d3f364d0827ad9f3e1bdb7e93b"

    enum class Problem { NO_KUMAPIE, DOWNLOAD }

    val browsed = MutableStateFlow<Long?>(null)

    @Volatile var restartPending = false

    fun get(context: Context): Hachidori = Hachidori.get(context).also {
        if (it.backend == null) it.backend = RemoteBackend(context.applicationContext, STORE)
        if (it.wordAudio == null) it.wordAudio = chimahon.audio.WordAudioSource.KUMAPIE_URL
        if (it.appAnki == null) it.appAnki = HachidoriAnki(context) { note -> browsed.value = note }::answer
        it.appAnkiTemplateStaysHere = true
    }

    fun minesToKumahon(context: Context) = get(context).ankiTarget == AnkiTarget.APP

    suspend fun mineTo(context: Context, kumahon: Boolean): Boolean = withContext(Dispatchers.Main) {
        val hachidori = get(context)
        val before = hachidori.ankiTarget
        hachidori.ankiTarget = if (kumahon) AnkiTarget.APP else AnkiTarget.ANKICONNECT
        if (!kumahon || hachidori.presetAnki(HachidoriAnki.NAME, HachidoriAnki.NAME, HachidoriAnki.PRESET)) {
            if (kumahon) context.getSharedPreferences("hachidori_mode", Context.MODE_PRIVATE).edit().putString("preset", HachidoriAnki.PRESET.toString()).apply()
            return@withContext true
        }
        hachidori.ankiTarget = before
        false
    }

    fun storeInstalled(context: Context) = context.packageManager.resolveContentProvider(STORE, 0) != null

    fun on(context: Context) = get(context).enabled && storeInstalled(context)

    suspend fun turnOn(context: Context): Problem? = withContext(Dispatchers.IO) {
        if (!storeInstalled(context)) return@withContext Problem.NO_KUMAPIE
        val hachidori = get(context)
        val old = hachidori.extensions.version()
        if (old?.endsWith(SHA.take(8)) != true) {
            try {
                hachidori.extensions.installFromUrl(ZIP, SHA)
                if (old != null) restartPending = true
            } catch (e: Exception) {
                Log.e("HachidoriMode", "extension install failed", e)
                return@withContext Problem.DOWNLOAD
            }
        }
        hachidori.enabled = true
        val prefs = context.getSharedPreferences("hachidori_mode", Context.MODE_PRIVATE)
        val preset = HachidoriAnki.PRESET.toString()
        if (minesToKumahon(context) && prefs.getString("preset", null) != preset && mineTo(context, true)) prefs.edit().putString("preset", preset).apply()
        null
    }

    fun turnOff(context: Context) {
        get(context).enabled = false
    }
}
