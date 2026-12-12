package kumahon.desktop

import chimahon.anilist.SeriesLinker
import chimahon.settings.DictOrder
import chimahon.settings.DictProfiles
import chimahon.settings.KumahonSettings
import kumahub.settings.SettingsSync
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean

class DesktopSettings(dir: File, device: () -> String, now: () -> Long = System::currentTimeMillis, private val dictionaries: DictionaryStore? = null) {
    private val file = File(dir, "settings.json")
    private val sync = KumahonSettings.sync(KumahonSettings.DESKTOP, File(dir, "settings-sync.json"), device, now, mapOf(DictOrder.KEY to DictOrder.EMPTY))

    @Synchronized fun values(): Map<String, Any?>? = if (!file.exists()) emptyMap() else
        runCatching { JSONObject(file.readText()).let { o -> o.keys().asSequence().associateWith { o.get(it) } } }.getOrNull()

    val anilistToken: String? get() = values()?.get("anilist_token") as? String
    val realDebridToken: String? get() = values()?.get("rd_token") as? String

    private fun dictsOf(id: String) = dictionaries!!.entriesOf(id).filter { !it.missing }.map { DictOrder.Dict(it.title, enabled = it.enabled, id = it.name) }

    private fun dictValues(): Map<String, Any?> = dictionaries?.let { store ->
        val order = sync.recorded(DictOrder.KEY) as? String
        val list = sync.recorded(DictProfiles.KEY) as? String
        if (!store.usable()) listOfNotNull(order?.let { DictOrder.KEY to it }, list?.let { DictProfiles.KEY to it }).toMap()
        else mapOf(
            DictOrder.KEY to DictOrder.outgoing(order, dictsOf(DictionaryStore.MAIN)),
            DictProfiles.KEY to DictProfiles.outgoing(list, store.profiles().associate { (id, name) -> id to DictProfiles.Local(name, dictsOf(id)) }),
        )
    }.orEmpty()

    @Synchronized fun put(req: JSONObject) { values()?.let { req.put(SettingsSync.PART, sync.outgoing(it + dictValues())) } }

    private fun applyOrder(id: String, order: String?) {
        val store = dictionaries ?: return
        val here = store.entriesOf(id).map { DictOrder.Dict(it.title, enabled = it.enabled, id = it.name) }
        val all = DictOrder.keepOneOn(DictOrder.apply(here + DictOrder.missingFrom(here, order), order)) { d -> store.entriesOf(id).any { it.name == d.id && !it.missing } }
        store.setProfileState(id, all.map { it.id }, all.filter { !it.enabled }.map { it.id }.toSet())
    }

    private fun applyProfiles(text: String) {
        val store = dictionaries ?: return
        val gone = DictProfiles.gone(text)
        for ((id, _) in store.profiles().drop(1)) if (id in gone) store.deleteProfile(id)
        for (pr in DictProfiles.live(text)) {
            if (store.profiles().none { it.first == pr.id }) store.createProfile(pr.id, pr.name) else if (pr.id != DictionaryStore.MAIN) store.renameProfile(pr.id, pr.name)
            applyOrder(pr.id, pr.order)
        }
    }

    @Synchronized fun take(answer: JSONObject): Set<String> {
        val have = values() ?: return emptySet()
        return sync.incoming(answer.optJSONObject(SettingsSync.PART), have + dictValues()) { changes ->
            val o = JSONObject(have)
            val profiles = changes[DictProfiles.KEY] as? String
            val locked = dictionaries?.usable() == false
            if (!locked) {
                if (profiles != null) applyProfiles(profiles)
                if (profiles == null || DictProfiles.order(profiles, DictionaryStore.MAIN) == null) (changes[DictOrder.KEY] as? String)?.let { applyOrder(DictionaryStore.MAIN, it) }
            }
            for ((k, v) in changes) if (k != DictOrder.KEY && k != DictProfiles.KEY) { if (v == null) o.remove(k) else o.put(k, v) }
            val part = File(file.path + ".part")
            part.writeText(o.toString())
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            if (locked) setOf(DictOrder.KEY, DictProfiles.KEY) else emptySet()
        }.also { taken -> if (taken.any { it == DictOrder.KEY || it == DictProfiles.KEY }) dictionaries?.onSync?.invoke() }
    }
}

class LinkFiller(private val links: File, private val linker: SeriesLinker) {
    private val tried = HashSet<String>()
    private val busy = AtomicBoolean(false)

    suspend fun fill(series: List<String>): Int {
        if (!busy.compareAndSet(false, true)) return 0
        try {
            val have = runCatching { JSONObject(links.readText()) }.getOrDefault(JSONObject())
            var added = 0
            for (s in series.filter { have.optLong(it) <= 0 && it !in tried }) {
                val id = try { linker.idFor(s) } catch (e: Exception) { break }
                tried += s
                if (id != null) { have.put(s, id); added++ }
            }
            if (added > 0) {
                val part = File(links.path + ".part")
                part.writeText(have.toString())
                Files.move(part.toPath(), links.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            }
            return added
        } finally {
            busy.set(false)
        }
    }
}
