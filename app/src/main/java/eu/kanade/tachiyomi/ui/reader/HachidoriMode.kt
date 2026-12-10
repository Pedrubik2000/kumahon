package eu.kanade.tachiyomi.ui.reader

import android.content.Context
import android.util.Log
import io.github.pedrubik2000.hachidori.AnkiTarget
import io.github.pedrubik2000.hachidori.Hachidori
import io.github.pedrubik2000.hachidori.RemoteBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object HachidoriMode {
    private const val STORE = "io.github.pedrubik2000.kumapie.mobile.hstore"
    private const val ZIP = "https://github.com/Pedrubik2000/hachidori/releases/download/android-0.5.3/hachidori-android-0.5.3.zip"
    private const val SHA = "7d90e497f9eeba3434bcd0322af6e713d3b5c9dfb8a39efd9dac1981d2c2c238"

    enum class Problem { NO_KUMAPIE, DOWNLOAD }

    fun get(context: Context): Hachidori = Hachidori.get(context).also {
        if (it.backend == null) it.backend = RemoteBackend(context.applicationContext, STORE)
        if (it.appAnki == null) it.appAnki = HachidoriAnki(context)::answer
    }

    fun minesToKumahon(context: Context) = get(context).ankiTarget == AnkiTarget.APP

    suspend fun mineTo(context: Context, kumahon: Boolean): Boolean = withContext(Dispatchers.Main) {
        val hachidori = get(context)
        val before = hachidori.ankiTarget
        hachidori.ankiTarget = if (kumahon) AnkiTarget.APP else AnkiTarget.ANKICONNECT
        if (!kumahon || hachidori.presetAnki(HachidoriAnki.NAME, HachidoriAnki.NAME, HachidoriAnki.PRESET)) return@withContext true
        hachidori.ankiTarget = before
        false
    }

    fun storeInstalled(context: Context) = context.packageManager.resolveContentProvider(STORE, 0) != null

    fun on(context: Context) = get(context).enabled && storeInstalled(context)

    suspend fun turnOn(context: Context): Problem? = withContext(Dispatchers.IO) {
        if (!storeInstalled(context)) return@withContext Problem.NO_KUMAPIE
        val hachidori = get(context)
        if (hachidori.extensions.version()?.endsWith(SHA.take(8)) != true) {
            try {
                hachidori.extensions.installFromUrl(ZIP, SHA)
            } catch (e: Exception) {
                Log.e("HachidoriMode", "extension install failed", e)
                return@withContext Problem.DOWNLOAD
            }
        }
        hachidori.enabled = true
        null
    }

    fun turnOff(context: Context) {
        get(context).enabled = false
    }
}
