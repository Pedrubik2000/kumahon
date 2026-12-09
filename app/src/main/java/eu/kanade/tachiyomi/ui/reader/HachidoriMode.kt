package eu.kanade.tachiyomi.ui.reader

import android.content.Context
import android.util.Log
import io.github.pedrubik2000.hachidori.Hachidori
import io.github.pedrubik2000.hachidori.RemoteBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object HachidoriMode {
    private const val STORE = "io.github.pedrubik2000.kumapie.mobile.hstore"
    private const val ZIP = "https://github.com/Pedrubik2000/hachidori/releases/download/android-0.5.2/hachidori-android-0.5.2.zip"
    private const val SHA = "feab1db1d566d6529967366f74c691f14f96cc7d1c73a27ab73c4123703eae4a"

    enum class Problem { NO_KUMAPIE, DOWNLOAD }

    fun get(context: Context): Hachidori = Hachidori.get(context).also {
        if (it.backend == null) it.backend = RemoteBackend(context.applicationContext, STORE)
    }

    fun storeInstalled(context: Context) = context.packageManager.resolveContentProvider(STORE, 0) != null

    fun on(context: Context) = get(context).enabled && storeInstalled(context)

    suspend fun turnOn(context: Context): Problem? = withContext(Dispatchers.IO) {
        if (!storeInstalled(context)) return@withContext Problem.NO_KUMAPIE
        val hachidori = get(context)
        if (hachidori.extensions.current() == null) {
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
