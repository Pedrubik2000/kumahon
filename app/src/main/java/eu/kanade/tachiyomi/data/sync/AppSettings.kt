package eu.kanade.tachiyomi.data.sync

import chimahon.anki.AnkiProfile
import chimahon.anki.AnkiProfileStore
import chimahon.settings.KumahonSettings
import kumahub.settings.DictProfiles
import kumahub.settings.SettingsSync
import chimahon.srs.Cards
import chimahon.srs.SyncTrigger
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.ui.dictionary.DictionaryPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kumahub.srs.SyncGate
import org.json.JSONObject
import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.download.service.DownloadPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.util.concurrent.atomic.AtomicReference

object AppSettings {
    fun ankiOf(p: AnkiProfile): Map<String, Any?> = mapOf(
        "anki_deck" to p.ankiDeck, "anki_model" to p.ankiModel, "anki_field_map" to p.ankiFieldMap, "anki_tags" to p.ankiTags,
        "anki_dup_check" to p.ankiDupCheck, "anki_dup_scope" to p.ankiDupScope, "anki_dup_action" to p.ankiDupAction,
    )

    fun withAnki(p: AnkiProfile, c: Map<String, Any?>) = p.copy(
        ankiDeck = c["anki_deck"] as? String ?: p.ankiDeck,
        ankiModel = c["anki_model"] as? String ?: p.ankiModel,
        ankiFieldMap = c["anki_field_map"] as? String ?: p.ankiFieldMap,
        ankiTags = c["anki_tags"] as? String ?: p.ankiTags,
        ankiDupCheck = c["anki_dup_check"] as? Boolean ?: p.ankiDupCheck,
        ankiDupScope = c["anki_dup_scope"] as? String ?: p.ankiDupScope,
        ankiDupAction = c["anki_dup_action"] as? String ?: p.ankiDupAction,
    )

    fun ankiOut(store: AnkiProfileStore, recorded: (String) -> Any?): Map<String, Any?> =
        if (store.getProfiles().isNotEmpty()) ankiOf(store.getActiveProfile())
        else ankiOf(AnkiProfile("", "")).keys.mapNotNull { k -> recorded(k)?.let { k to it } }.toMap()

    fun syncIdOf(store: AnkiProfileStore, p: AnkiProfile): String = if (p.id == store.getProfiles().firstOrNull()?.id) DictProfiles.MAIN else p.syncId

    fun ensureSyncIds(store: AnkiProfileStore) = synchronized(store) {
        for (p in store.getProfiles().drop(1)) if (p.syncId.isBlank()) store.updateProfile(p.copy(syncId = DictProfiles.newId()))
    }

    fun longs(v: Any?): List<Long>? = (v as? List<*>)?.map { (it as Number).toLong() }

    private fun <T> Preference<T>.ifSet(): T? = if (isSet()) get() else null

    private fun sync(app: android.content.Context) = KumahonSettings.sync(KumahonSettings.ANDROID, File(app.filesDir, "kumasync/settings.json"), { Cards.peer(app).deviceName() }, defaults = ankiOf(AnkiProfile("", "")))

    fun install(app: android.content.Context) {
        val dl by lazy { Injekt.get<DownloadPreferences>() }
        val profiles by lazy { Injekt.get<DictionaryPreferences>().profileStore }
        val al by lazy { Injekt.get<TrackerManager>().aniList }
        val settings = sync(app)
        if (!File(app.filesDir, "kumasync/read1.json").isFile) {
            val prefs = chimahon.srs.AndroidPeerPrefs(app)
            prefs.put(kumahub.srs.PeerSync.SINCE, null)
            prefs.put(kumahub.settings.QuickSettings.SINCE, null)
            File(app.filesDir, "kumasync/hub_parts.json").delete()
        }
        val reading = eu.kanade.tachiyomi.data.pace.Pace.reading
        reading.changed = { SyncTrigger.quick(app, "reading choice") }
        HomeShare.me = { Cards.peer(app).deviceName() }
        HomeShare.state(File(app.filesDir, "kumasync/settings.json"))
        fun values(): Map<String, Any?> = ankiOut(profiles, settings::recorded) + mapOf(
            "rd_token" to dl.realDebridToken().ifSet(),
            "anilist_token" to al.loadOAuth()?.accessToken,
            "rd_sources_order" to dl.realDebridSourceOrder().ifSet(),
            "rd_sources_off" to dl.realDebridSourcesOff().ifSet(),
        ) + HomeShare.values()
        val seen = AtomicReference<String>()
        val state = File(app.filesDir, "kumasync/settings.json")
        fun out() = reading.outgoing(settings.outgoing(values())).also { HomeShare.load(state); seen.set(values().toString()) }
        fun take(part: JSONObject?) = KumahonSettings.receive(settings, part.also { reading.incoming(it) }, values(), {
            HomeShare.load(state)
            seen.set(values().toString())
        }) { changes ->
            val failed = mutableSetOf<String>()
            for ((k, v) in changes) {
                runCatching {
                    when (k) {
                        "rd_token" -> if (v is String) dl.realDebridToken().set(v) else dl.realDebridToken().delete()
                        "rd_sources_order" -> longs(v)?.let { dl.realDebridSourceOrder().set(it) } ?: dl.realDebridSourceOrder().delete()
                        "rd_sources_off" -> longs(v)?.let { dl.realDebridSourcesOff().set(it) } ?: dl.realDebridSourcesOff().delete()
                        "anilist_token" -> runBlocking { if (v is String) al.adopt(v) else al.logout() }
                    }
                }.onFailure { failed += k }
            }
            val anki = changes.filterKeys { it in KumahonSettings.ANKI }
            val ignored = anki.filterValues { it == null }.keys
            if (anki.any { it.value != null }) {
                runCatching { check(!profiles.isCorrupt()); profiles.edit { withAnki(this, anki) } }.onFailure { failed += anki.keys - ignored }
            }
            KumahonSettings.WriteResult(failed, ignored)
        }
        Cards.settingsOut = { req -> req.put(SettingsSync.PART, out()) }
        Cards.settingsIn = { answer -> take(answer.optJSONObject(SettingsSync.PART)) }
        Cards.settingsPart = Cards.SettingsPart(::out) { take(it) }
        ChapterSync.start()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            HomeShare.load(state)
            val tokens = Injekt.get<TrackPreferences>()
            val dict = Injekt.get<DictionaryPreferences>()
            merge(
                dl.realDebridToken().changes().drop(1), dl.realDebridSourceOrder().changes().drop(1), dl.realDebridSourcesOff().changes().drop(1),
                dict.rawProfiles().changes().drop(1), dict.rawActiveProfileId().changes().drop(1), tokens.trackToken(al).changes().drop(1),
                eu.kanade.tachiyomi.data.pace.Pace.all.drop(1),
            ).debounce(SyncGate.COALESCE_MS).collect { if (values().toString() != seen.get()) SyncTrigger.quick(app, "setting changed") }
        }
    }
}
