package eu.kanade.domain.sync

import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import java.util.UUID

/** Trim 3: the sync service is gone; only this install's id is left (the stats and Anki exports sign their data with it). */
class SyncPreferences(
    private val preferenceStore: PreferenceStore,
) {
    fun uniqueDeviceID(): String {
        val uniqueIDPreference = preferenceStore.getString(Preference.appStateKey("unique_device_id"), "")
        var uniqueID = uniqueIDPreference.get()
        if (uniqueID.isBlank()) {
            uniqueID = UUID.randomUUID().toString()
            uniqueIDPreference.set(uniqueID)
        }
        return uniqueID
    }
}
