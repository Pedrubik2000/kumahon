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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object ActiveProfileSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("kumahon_active_profile", Context.MODE_PRIVATE)

    private fun call(context: Context): (String, String) -> String = { fn, a -> HachidoriStores.backend(context.applicationContext).call(fn, a) }

    fun pushed(context: Context, store: AnkiProfileStore) {
        scope.launch {
            lock.withLock {
                runCatching {
                    AppSettings.ensureSyncIds(store)
                    val id = AppSettings.syncIdOf(store, store.getActiveProfile()).ifBlank { return@runCatching }
                    prefs(context).edit().putLong("seen", ActiveProfile.push(call(context), id, System.currentTimeMillis())).apply()
                }.onFailure { Log.w("kumahon", "active profile out: $it") }
            }
        }
    }

    fun follow(context: Context, store: AnkiProfileStore) {
        scope.launch {
            lock.withLock { runCatching {
                AppSettings.ensureSyncIds(store)
                val profiles = store.getProfiles()
                val current = AppSettings.syncIdOf(store, store.getActiveProfile())
                fun local(id: String) = if (id == DictProfiles.MAIN) profiles.firstOrNull() else profiles.firstOrNull { it.syncId == id }
                val seen = prefs(context).getLong("seen", 0)
                ActiveProfile.follow(call(context), current, seen) { local(it) != null }?.let { (id, t) ->
                    if (AppSettings.syncIdOf(store, store.getActiveProfile()) != current) return@let
                    store.setActiveProfile(local(id)!!.id)
                    prefs(context).edit().putLong("seen", maxOf(seen, t)).apply()
                }
            }.onFailure { Log.w("kumahon", "active profile in: $it") } }
        }
    }
}
