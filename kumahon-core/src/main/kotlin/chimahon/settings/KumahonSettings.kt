package chimahon.settings

import java.io.File

object KumahonSettings {
    val SHARED = mapOf("rd_token" to "shared.rd_token", "anilist_token" to "shared.anilist_token")
    val ANKI = setOf("anki_deck", "anki_model", "anki_field_map", "anki_tags", "anki_dup_check", "anki_dup_scope", "anki_dup_action")
    val ANDROID = SHARED.keys + ANKI + setOf("rd_sources_order", "rd_sources_off", SharedHome.KEY)
    val DESKTOP = SHARED.keys

    fun sync(keys: Set<String>, state: File, device: () -> String, now: () -> Long = System::currentTimeMillis, defaults: Map<String, Any?> = emptyMap()): kumahub.settings.SettingsSync {
        val (name, key) = kumahub.settings.SettingsSync.names(keys, SHARED, "kumahon.")
        return kumahub.settings.SettingsSync(state, device, name, key, now, defaults)
    }
}
