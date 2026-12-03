package eu.kanade.tachiyomi.ui.dictionary

import android.os.SystemClock
import android.util.Log
import chimahon.DictionaryPaths
import chimahon.DictionaryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

internal object DictionaryLookupWarmup {
    private var lookupWarmedFor: String? = null

    /**
     * Runs one throwaway lookup off the main thread, after the repository's engine is rebuilt, so the first real tap
     * does not pay for paging in the mmapped dictionary indexes, the language's deinflector rules and the JNI classes.
     * Same repository session (no second copy of the dictionaries). Once per profile/language.
     */
    fun warmLookup(repository: DictionaryRepository, paths: DictionaryPaths, languageCode: String) {
        val key = "$languageCode|${paths.hashCode()}"
        synchronized(this) {
            if (lookupWarmedFor == key) return
            lookupWarmedFor = key
        }
        if (paths.termPaths.isEmpty()) return
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val t0 = SystemClock.elapsedRealtime()
                repository.warmUp(paths)
                val t1 = SystemClock.elapsedRealtime()
                val word = when (languageCode.lowercase()) {
                    "en" -> "running"
                    "de" -> "gehen"
                    "es" -> "hablando"
                    "fr" -> "parlons"
                    "it" -> "parlare"
                    "ru" -> "говорить"
                    "ko" -> "먹었다"
                    "zh" -> "中国"
                    "ar" -> "كتاب"
                    else -> "食べている"
                }
                val r = repository.lookup(word, paths, languageCode)
                Log.d(TAG, "warmLookup engine_ms=${t1 - t0} first_lookup_ms=${SystemClock.elapsedRealtime() - t1} results=${r.results.size} lang=$languageCode")
            } catch (e: Throwable) {
                Log.w(TAG, "warmLookup failed", e)
                synchronized(this@DictionaryLookupWarmup) { lookupWarmedFor = null }
            }
        }
    }

    const val TAG = "KumahonLookupWarm"
}
