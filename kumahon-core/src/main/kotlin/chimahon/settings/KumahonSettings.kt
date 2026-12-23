package chimahon.settings

import java.io.File

object KumahonSettings {
    data class WriteResult(val retry: Set<String>, val ignored: Set<String> = emptySet())

    fun receive(
        sync: kumahub.settings.SettingsSync,
        part: org.json.JSONObject?,
        values: Map<String, Any?>,
        afterSave: () -> Unit = {},
        write: (Map<String, Any?>) -> WriteResult,
    ): Set<String> {
        var retry = emptySet<String>()
        val saved = sync.incoming(part, values) { changes ->
            val result = write(changes)
            retry = result.retry
            result.ignored + retry
        }
        afterSave()
        check(retry.isEmpty()) { "Could not save ${retry.size} settings" }
        return saved
    }

    val SHARED = mapOf("rd_token" to "shared.rd_token", "anilist_token" to "shared.anilist_token")
    val ANKI = setOf("anki_deck", "anki_model", "anki_field_map", "anki_tags", "anki_dup_check", "anki_dup_scope", "anki_dup_action")
    val ANDROID = SHARED.keys + ANKI + setOf("rd_sources_order", "rd_sources_off", SharedHome.KEY)
    val DESKTOP = SHARED.keys

    private const val APP = "kumahon."

    fun sync(keys: Set<String>, state: File, device: () -> String, now: () -> Long = System::currentTimeMillis, defaults: Map<String, Any?> = emptyMap()): kumahub.settings.SettingsSync {
        val (fixedName, fixedKey) = kumahub.settings.SettingsSync.names(keys, SHARED, APP)
        val perDevice = SharedHome.KEY in keys
        val name = { k: String -> if (perDevice && k.startsWith(SharedHome.PREFIX)) APP + k else fixedName(k) }
        val key = { n: String -> if (perDevice && n.startsWith(APP + SharedHome.PREFIX)) n.removePrefix(APP) else fixedKey(n) }
        return kumahub.settings.SettingsSync(state, device, name, key, now, defaults)
    }

    fun homeParts(part: org.json.JSONObject?): Map<String, String> = part?.keys()?.asSequence().orEmpty()
        .filter { it.startsWith(APP + SharedHome.PREFIX) }
        .mapNotNull { n -> (part?.optJSONObject(n)?.opt("v") as? String)?.let { n.removePrefix(APP) to it } }.toMap()

    fun recordedHome(state: File): Map<String, String> = runCatching {
        homeParts(org.json.JSONObject(state.readText()))
    }.getOrDefault(emptyMap())
}
