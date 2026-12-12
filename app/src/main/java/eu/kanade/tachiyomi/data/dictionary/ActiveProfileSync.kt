package eu.kanade.tachiyomi.data.dictionary

import android.content.Context
import android.util.Log
import chimahon.anki.AnkiProfileStore
import chimahon.settings.ActiveProfile
import chimahon.settings.DictProfiles
import eu.kanade.tachiyomi.data.sync.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object ActiveProfileSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("kumahon_active_profile", Context.MODE_PRIVATE)

    private fun call(context: Context): (String, String) -> String = { fn, a -> HachidoriStores.backend(context.applicationContext).call(fn, a) }

    fun pushed(context: Context, store: AnkiProfileStore) {
        val id = AppSettings.syncIdOf(store, store.getActiveProfile()).ifBlank { return }
        scope.launch {
            runCatching { prefs(context).edit().putLong("seen", ActiveProfile.push(call(context), id, System.currentTimeMillis())).apply() }
                .onFailure { Log.w("kumahon", "active profile out: $it") }
        }
    }

    fun follow(context: Context, store: AnkiProfileStore) {
        scope.launch {
            runCatching {
                val profiles = store.getProfiles()
                val current = AppSettings.syncIdOf(store, store.getActiveProfile())
                fun local(id: String) = if (id == DictProfiles.MAIN) profiles.firstOrNull() else profiles.firstOrNull { it.syncId == id }
                ActiveProfile.follow(call(context), current, prefs(context).getLong("seen", 0)) { local(it) != null }?.let { (id, t) ->
                    store.setActiveProfile(local(id)!!.id)
                    prefs(context).edit().putLong("seen", t).apply()
                }
            }.onFailure { Log.w("kumahon", "active profile in: $it") }
        }
    }
}
