package eu.kanade.tachiyomi.data.sync

import chimahon.anki.AnkiProfile
import chimahon.anki.AnkiProfileStore
import chimahon.chardict.CharacterDictionary
import chimahon.settings.DictOrder
import chimahon.settings.DictProfiles
import chimahon.settings.DictTitles
import chimahon.settings.KumahonSettings
import kumahub.settings.SettingsSync
import chimahon.srs.Cards
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.ui.dictionary.DictionaryPreferences
import kotlinx.coroutines.runBlocking
import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.download.service.DownloadPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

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

    fun dictsOf(p: AnkiProfile, disk: Map<String, String>, hidden: Set<String>): List<DictOrder.Dict> =
        (p.dictionaryOrder + disk.keys.filter { it !in p.dictionaryOrder }).distinct().map { id ->
            DictOrder.Dict(disk[id] ?: id, enabled = p.enabledDictionaries.isEmpty() || id in p.enabledDictionaries, hidden = id in hidden, id = id)
        }

    fun dictOrderOf(p: AnkiProfile, disk: Map<String, String>, hidden: Set<String>, recorded: String?): String =
        DictOrder.outgoing(recorded, dictsOf(p, disk, hidden).filter { it.id in disk && !it.hidden })

    fun withDictOrder(p: AnkiProfile, disk: Map<String, String>, hidden: Set<String>, order: String): AnkiProfile {
        val all = DictOrder.keepOneOn(DictOrder.apply(dictsOf(p, disk, hidden), order)) { it.id in disk && !it.hidden }
        return p.copy(dictionaryOrder = all.map { it.id }, enabledDictionaries = if (all.all { it.enabled }) emptySet() else all.filter { it.enabled }.map { it.id }.toSet())
    }

    fun ankiOut(store: AnkiProfileStore, recorded: (String) -> Any?): Map<String, Any?> =
        if (store.getProfiles().isNotEmpty()) ankiOf(store.getActiveProfile())
        else ankiOf(AnkiProfile("", "")).keys.mapNotNull { k -> recorded(k)?.let { k to it } }.toMap()

    fun mainProfile(store: AnkiProfileStore): AnkiProfile = store.getProfiles().firstOrNull() ?: store.getActiveProfile()

    fun dictOrderOut(store: AnkiProfileStore, disk: Map<String, String>, hidden: Set<String>, recorded: String?): String =
        dictOrderOf(mainProfile(store), disk, hidden, recorded)

    fun applyDictOrder(store: AnkiProfileStore, disk: Map<String, String>, hidden: Set<String>, order: String) =
        store.updateProfile(withDictOrder(mainProfile(store), disk, hidden, order))

    fun syncIdOf(store: AnkiProfileStore, p: AnkiProfile): String = if (p.id == store.getProfiles().firstOrNull()?.id) DictProfiles.MAIN else p.syncId

    private fun ensureSyncIds(store: AnkiProfileStore) {
        for (p in store.getProfiles().drop(1)) if (p.syncId.isBlank()) store.updateProfile(p.copy(syncId = DictProfiles.newId()))
    }

    fun profilesOut(store: AnkiProfileStore, disk: Map<String, String>, hidden: Set<String>, recorded: String?): String = synchronized(store) {
        ensureSyncIds(store)
        val local = LinkedHashMap<String, DictProfiles.Local>()
        for (p in store.getProfiles()) local[syncIdOf(store, p)] = DictProfiles.Local(p.name, dictsOf(p, disk, hidden).filter { it.id in disk && !it.hidden })
        DictProfiles.outgoing(recorded, local)
    }

    fun takeDicts(store: AnkiProfileStore, disk: Map<String, String>, hidden: Set<String>, changes: Map<String, Any?>, delete: (String) -> Boolean = store::deleteProfile) = synchronized(store) {
        check(store.getProfiles().isNotEmpty()) { "profile list unreadable" }
        val text = changes[DictProfiles.KEY] as? String
        if (text != null) {
            ensureSyncIds(store)
            val gone = DictProfiles.gone(text)
            for (p in store.getProfiles().drop(1)) if (p.syncId in gone) delete(p.id)
            for (pr in DictProfiles.live(text)) {
                val have = store.getProfiles()
                val mine = if (pr.id == DictProfiles.MAIN) have.first() else have.firstOrNull { it.syncId == pr.id }
                    ?: have.first().copy(id = java.util.UUID.randomUUID().toString(), name = pr.name, syncId = pr.id, dictionaryOrder = emptyList(), enabledDictionaries = emptySet()).also { store.addProfile(it, select = false) }
                store.updateProfile(withDictOrder(if (pr.id == DictProfiles.MAIN) mine else mine.copy(name = pr.name), disk, hidden, pr.order))
            }
        }
        if (text == null || DictProfiles.order(text, DictProfiles.MAIN) == null) (changes[DictOrder.KEY] as? String)?.let { applyDictOrder(store, disk, hidden, it) }
    }

    private fun dictValues(app: android.content.Context, profiles: AnkiProfileStore, recorded: (String) -> String?): Map<String, Any?> {
        val readable = profiles.getProfiles().isNotEmpty()
        val order = recorded(DictOrder.KEY)
        val list = recorded(DictProfiles.KEY)
        return listOfNotNull(
            (if (readable) dictOrderOut(profiles, disk(app), hidden(app), order) else order)?.let { DictOrder.KEY to it },
            (if (readable) profilesOut(profiles, disk(app), hidden(app), list) else list)?.let { DictProfiles.KEY to it },
        ).toMap()
    }

    fun resetProfiles(app: android.content.Context) {
        val prefs = Injekt.get<DictionaryPreferences>()
        if (!prefs.resetBrokenProfiles()) return
        sync(app).let { it.reset(dictValues(app, prefs.profileStore) { null }, DictOrder.KEY, DictProfiles.KEY) }
    }

    private fun disk(app: android.content.Context): Map<String, String> {
        val types = listOf("term", "frequency", "pitch", "kanji").map { File(File(app.getExternalFilesDir(null), "dictionaries"), it) }
        return types.flatMap { t -> t.listFiles { f -> f.isDirectory }?.map { it.name }.orEmpty() }.distinct().associateWith { DictTitles.of(types, it) ?: it }
    }

    private fun hidden(app: android.content.Context): Set<String> = CharacterDictionary.seriesNames(app) + CharacterDictionary.TITLE

    fun longs(v: Any?): List<Long>? = (v as? List<*>)?.map { (it as Number).toLong() }

    private fun <T> Preference<T>.ifSet(): T? = if (isSet()) get() else null

    private fun sync(app: android.content.Context) = KumahonSettings.sync(KumahonSettings.ANDROID, File(app.filesDir, "kumasync/settings.json"), { Cards.peer(app).deviceName() }, defaults = ankiOf(AnkiProfile("", "")) + (DictOrder.KEY to DictOrder.EMPTY))

    fun install(app: android.content.Context) {
        val dl by lazy { Injekt.get<DownloadPreferences>() }
        val profiles by lazy { Injekt.get<DictionaryPreferences>().profileStore }
        val al by lazy { Injekt.get<TrackerManager>().aniList }
        val settings = sync(app)
        fun dictValues() = dictValues(app, profiles) { settings.recorded(it) as? String }
        fun values(): Map<String, Any?> = ankiOut(profiles, settings::recorded) + dictValues() + mapOf(
            "rd_token" to dl.realDebridToken().ifSet(),
            "anilist_token" to al.loadOAuth()?.accessToken,
            "rd_sources_order" to dl.realDebridSourceOrder().ifSet(),
            "rd_sources_off" to dl.realDebridSourcesOff().ifSet(),
        )
        Cards.settingsOut = { req -> req.put(SettingsSync.PART, settings.outgoing(values())) }
        Cards.settingsIn = { answer ->
            settings.incoming(answer.optJSONObject(SettingsSync.PART), values()) { changes ->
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
                val dicts = changes.filterKeys { it == DictOrder.KEY || it == DictProfiles.KEY }
                if (dicts.isNotEmpty()) runCatching { takeDicts(profiles, disk(app), hidden(app), dicts, Injekt.get<DictionaryPreferences>()::deleteProfileWithOverrides) }.onFailure { failed += dicts.keys }
                val anki = changes.filterKeys { it in KumahonSettings.ANKI }
                failed += anki.filterValues { it == null }.keys
                if (anki.any { it.value != null }) {
                    runCatching { check(!profiles.isCorrupt()); profiles.edit { withAnki(this, anki) } }.onFailure { failed += anki.keys }
                }
                failed
            }
        }
    }
}
