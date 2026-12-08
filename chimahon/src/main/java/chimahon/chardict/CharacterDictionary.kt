package chimahon.chardict

import kumahub.chardict.*


import android.content.Context
import android.text.format.DateUtils
import chimahon.HoshiDicts
import chimahon.lang.JapaneseModel
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * kumahon's own character dictionaries: one small HIDDEN one per work the reader opened (a folder in filesDir/chardicts, never in a
 * profile or the dictionary list), plus its prequels' characters. What the reader opened, the status line, the switches, and the faces,
 * looked up in a HoshiDicts session over those folders. The build and the import are `CharacterDictionaryJob` in :app.
 */
object CharacterDictionary {
    /** The title of the OLD combined dictionary the job used to import: only the clean-up of it uses this. */
    const val TITLE = YomitanCharacterZip.DEFAULT_TITLE

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("kumahon_chardict", Context.MODE_PRIVATE)
    private fun list(context: Context, key: String): List<String> =
        runCatching { JSONArray(prefs(context).getString(key, "[]")).let { a -> (0 until a.length()).map(a::getString) } }.getOrDefault(emptyList())

    fun facesEnabled(context: Context) = prefs(context).getBoolean("faces", true)
    fun setFacesEnabled(context: Context, on: Boolean) { prefs(context).edit().putBoolean("faces", on).apply() }

    /** The whole feature: off = no builds and the folders are deleted ([setEnabled]). */
    fun enabled(context: Context) = prefs(context).getBoolean("enabled", true)
    @Synchronized fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("enabled", on).apply()
        if (!on) { release(); trash(root(context)); touch(context) }
    }

    fun root(context: Context) = File(context.filesDir, "chardicts")
    /** The folder name of a work (a name this long fits a file system). */
    private fun folder(work: String) = CharacterEntry.workKey(work).let { it.take(50) + "-" + it.hashCode().toUInt() }
    /** Never the root: a work whose key is empty ("!?") has no folder. */
    fun dirOf(context: Context, work: String): File {
        require(CharacterEntry.workKey(work).isNotEmpty()) { "work without a key" }
        return File(root(context), folder(work))
    }

    /** Puts [imported] in place as [work]'s folder; sessions are closed meanwhile (faces() waits), and a switch turned off during the build wins. */
    @Synchronized fun install(context: Context, work: String, imported: File, ownStatus: String?) {
        release()
        val dest = dirOf(context, work)
        dest.deleteRecursively()
        dest.parentFile?.mkdirs()
        try {
            check(imported.renameTo(dest) || imported.copyRecursively(dest, overwrite = true)) { "could not move $work" }
        } catch (e: Exception) {
            dest.deleteRecursively()
            throw e
        }
        if (!enabled(context)) { dest.deleteRecursively(); return }
        markBuilt(context, ownStatus)
    }
    /** Renamed away first, then deleted: a session opening the folders meanwhile never sees a half-deleted one (names starting with "." are skipped). */
    private fun trash(f: File) {
        if (!f.exists()) return
        val t = File(f.parentFile, ".trash-" + f.name)
        t.deleteRecursively()
        if (f.renameTo(t)) t.deleteRecursively() else f.deleteRecursively()
    }
    private fun folders(context: Context) = root(context).listFiles { f -> f.isDirectory && !f.name.startsWith(".") }.orEmpty()

    private fun built(context: Context): Set<String> {
        // a crash between trash()'s rename and delete leaves a .trash-* folder behind
        root(context).listFiles { f -> f.name.startsWith(".trash-") }?.forEach { it.deleteRecursively() }
        return folders(context).map { it.name }.toSet()
    }

    /** The old combined dictionary is cleaned out once ([CharacterDictionaryJob.removeLegacy]). */
    fun legacyGone(context: Context) = prefs(context).getBoolean("legacyGone", false)
    fun markLegacyGone(context: Context) { prefs(context).edit().putBoolean("legacyGone", true).apply(); imported++ }

    /** The works the reader opened, in order (a Japanese title when known, else the title). */
    fun works(context: Context) = list(context, "works")

    /** Time of the last change to the folders (ms), 0 = none. Kept in memory (the draw path asks): loaded once, updated by [touch]. */
    @Volatile private var builtAtCache = -1L
    fun builtAt(context: Context): Long {
        var v = builtAtCache
        if (v < 0) { v = prefs(context).getLong("builtAt", 0); builtAtCache = v }
        return v
    }
    fun present(context: Context) = builtAt(context) > 0

    /** The folders changed (a work built or removed): faces' sessions and cache start again. */
    @Synchronized private fun touch(context: Context) {
        val now = if (built(context).isEmpty()) 0L else System.currentTimeMillis()
        prefs(context).edit().putLong("builtAt", now).apply()
        builtAtCache = now
        File(context.cacheDir, "faces").deleteRecursively()
        imported++ // open lookup sessions take the new set of folders
    }

    fun ownFolder(context: Context, work: String?): File? =
        work?.takeIf { enabled(context) && CharacterEntry.workKey(it).isNotEmpty() }?.let { dirOf(context, it) }?.takeIf { it.isDirectory }
    fun termFolders(context: Context, work: String?): List<String> = listOfNotNull(ownFolder(context, work)?.absolutePath)
    /** The dictName of every per-series dictionary (its folder name), for [CharacterEntry.sourceLabel]. */
    // not @Synchronized: the main thread asks while faces() may hold the lock for a whole page; a race = one more listing
    @Volatile private var namesAt = -1
    @Volatile private var names = emptySet<String>()
    fun seriesNames(context: Context): Set<String> {
        if (namesAt != imported) { names = folders(context).map { it.name }.toSet(); namesAt = imported }
        return names
    }

    /** Disk check, off the main thread: forgets a build whose folders are gone. */
    fun verify(context: Context) { if (builtAt(context) > 0 && built(context).isEmpty()) touch(context) }

    /** True while the old dictionary's files are being removed: [DictionaryRepository] opens no session then. */
    @Volatile var importing = false

    /** The reader opened [title]: added to the set (the job comes later). True when the set changed. */
    @Synchronized
    fun note(context: Context, title: String, mangaId: Long = 0): Boolean {
        val before = works(context)
        val now = System.currentTimeMillis()
        val key = CharacterEntry.workKey(title.trim())
        if (key.isEmpty()) return false
        // which manga it is, for [CharacterDictionaryJob.sweep] (the tracker's status)
        if (mangaId != 0L && key.isNotEmpty() && mangaIds(context)[key] != mangaId) prefs(context).edit().putString("mangaIds", JSONObject((mangaIds(context) + (key to mangaId)) as Map<*, *>).toString()).apply()
        // when each work was last opened (workKey to ms); written at most hourly per work
        val opened = openedAt(context).toMutableMap()
        val added = ReadWorks.add(before, title.trim())
        // legacy works have no time yet: stamp them now so they can age out
        var stale = key.isNotEmpty() && now - (opened[key] ?: 0) > 3_600_000
        if (stale) opened[key] = now
        for (w in added) if (opened.putIfAbsent(CharacterEntry.workKey(w), now) == null) stale = true
        val recent = added.sortedByDescending { opened[CharacterEntry.workKey(it)] ?: now }.take(30).toSet()
        val after = added.filter { it in recent || (opened[CharacterEntry.workKey(it)] ?: now) >= now - 180L * 24 * 3600_000 }
        if (after == before && !stale) return false
        val e = prefs(context).edit()
        if (after != before) e.putString("works", JSONArray(after).toString())
        if (stale) e.putString("openedAt", JSONObject(opened.filterKeys { k -> after.any { CharacterEntry.workKey(it) == k } } as Map<*, *>).toString())
        e.apply()
        return after != before
    }

    private fun longMap(context: Context, key: String): Map<String, Long> =
        runCatching { JSONObject(prefs(context).getString(key, "{}") ?: "{}").let { o -> o.keys().asSequence().associateWith { o.getLong(it) } } }.getOrDefault(emptyMap())
    private fun openedAt(context: Context) = longMap(context, "openedAt")
    /** workKey to the manga's id, as the reader last opened it. */
    fun mangaIds(context: Context) = longMap(context, "mangaIds")

    /** Works AniList had no media for, workKey to when it was tried: left out of [needsRebuild] for a week. */
    private fun notFoundAt(context: Context) = longMap(context, "notFound")

    /** [notFound] are tried now; the [resolved] ones are not "not found" any more. */
    fun recordNotFound(context: Context, notFound: List<String>, resolved: List<String> = emptyList()) {
        val map = notFoundAt(context).toMutableMap()
        resolved.forEach { map.remove(CharacterEntry.workKey(it)) }
        notFound.forEach { map[CharacterEntry.workKey(it)] = System.currentTimeMillis() }
        prefs(context).edit().putString("notFound", JSONObject(map as Map<*, *>).toString()).apply()
    }

    /** The works to build now: no folder yet, and AniList did not fail to find them in the last week. */
    fun pending(context: Context): List<String> {
        val have = built(context)
        val ids = mangaIds(context) // a work without a manga id (noted by an older version) waits until the reader opens it again
        return ReadWorks.pending(works(context), notFoundAt(context), System.currentTimeMillis())
            .filter { CharacterEntry.workKey(it) in ids && folder(it) !in have }
    }
    fun needsBuild(context: Context) = enabled(context) && pending(context).isNotEmpty()

    /** [work] is finished on AniList (or no longer read): its folder is deleted and it leaves the set until the reader opens it again. */
    @Synchronized fun finish(context: Context, work: String) {
        release()
        val key = CharacterEntry.workKey(work)
        if (key.isNotEmpty()) trash(dirOf(context, work))
        prefs(context).edit().putString("works", JSONArray(works(context).filter { CharacterEntry.workKey(it) != key }).toString()).apply()
        touch(context)
    }

    /** Folders of works that are no longer in the set (aged out): deleted. */
    @Synchronized fun prune(context: Context) {
        val keep = works(context).map(::folder).toSet()
        val gone = folders(context).filter { it.name !in keep }
        if (gone.isEmpty()) return
        release()
        gone.forEach(::trash)
        touch(context)
    }

    /** The job's progress line ("" = not running) and the last failure. */
    @Synchronized fun setBuilding(context: Context, progress: String) { prefs(context).edit().putString("building", progress).putLong("buildingAt", System.currentTimeMillis()).apply() }
    /** Clears the progress line only while it is still [own] (a newer "waiting" stays); atomic with [setBuilding]. */
    @Synchronized fun clearBuilding(context: Context, own: String) { if (building(context) == own) setBuilding(context, "") }
    fun building(context: Context): String = prefs(context).getString("building", "").orEmpty()
    fun setError(context: Context, message: String) { prefs(context).edit().putString("error", message).apply() }

    /** Counts changes the lookup sessions have to follow (DictionaryTab reopens when it changed). */
    @Volatile var imported = 0
        private set

    /** A work's folder is in place. [ownStatus]: the job's own status text; `building` is cleared only while it still holds that (a newer "waiting" stays). */
    @Synchronized fun markBuilt(context: Context, ownStatus: String? = null) {
        val e = prefs(context).edit().putString("error", "")
        if (ownStatus == null || building(context) == ownStatus) e.putString("building", "")
        e.apply()
        touch(context)
    }

    fun status(context: Context): String {
        val p = prefs(context)
        // a build that died with the process leaves its line behind: stale after half an hour
        p.getString("building", "").orEmpty().takeIf { it.isNotEmpty() && System.currentTimeMillis() - p.getLong("buildingAt", 0) < 30 * 60_000 }?.let { return "Building: $it" }
        val error = p.getString("error", "").orEmpty().takeIf { it.isNotEmpty() }?.let { " (last try failed: $it)" }.orEmpty()
        return "${built(context).size} series$error"
    }

    // --- faces ---

    private var session = 0L
    private var sessionStamp = 0L
    private val missing = HashSet<String>()

    /** Closes the lookup session: call before the dictionary's files are replaced. */
    @Synchronized
    fun release() {
        if (session != 0L) HoshiDicts.destroyLookupObject(session)
        session = 0
    }

    private var sessionDir: File? = null

    private fun session(context: Context, dir: File): Long {
        val stamp = builtAt(context)
        if (session != 0L && sessionStamp == stamp && sessionDir == dir) return session
        release()
        missing.clear()
        session = HoshiDicts.createLookupObject().also {
            HoshiDicts.rebuildQuery(it, arrayOf(dir.absolutePath), emptyArray(), emptyArray(), emptyArray())
        }
        sessionStamp = stamp
        sessionDir = dir
        return session
    }

    /**
     * The characters named in [text] ([words]: its split) with their portraits' JPEG bytes. [work] is the Japanese title of the manga
     * being read (null: any work's character). Pictures are kept as files in cacheDir/faces/<hash>.jpg, as kumapie does.
     */
    @Synchronized
    fun faces(context: Context, text: String, words: List<JapaneseModel.Token>, work: String?, autoKnown: (String) -> Boolean, commonWord: (List<JapaneseModel.Token>) -> Boolean = { false }): List<FaceMatcher.Hit>? {
        if (!enabled(context) || !present(context)) return null
        verify(context) // worker thread
        if (!present(context)) return null
        val own = ownFolder(context, work) ?: return emptyList()
        val s = session(context, own)
        val dict = object : CharacterDict {
            override fun glossaries(word: String) = HoshiDicts.query(s, word).flatMap { t -> t.glossaries.map { Glossary(it.dictName, it.glossary) } }
            override fun media(dict: String, path: String) = HoshiDicts.getMediaFile(s, dict, path)
        }
        val dir = File(context.cacheDir, "faces").apply { mkdirs() }
        val cache = { key: String, compute: () -> ByteArray? ->
            val full = "$sessionStamp\n$key"
            val name = java.security.MessageDigest.getInstance("SHA-1").digest(full.toByteArray()).joinToString("") { "%02x".format(it) }
            val file = File(dir, "$name.jpg")
            if (file.exists()) {
                file.readBytes()
            } else if (full in missing) {
                null
            } else {
                val bytes = compute()
                if (bytes != null) file.writeBytes(bytes) else missing += full
                bytes
            }
        }
        return FaceMatcher(dict, autoKnown, cache, commonWord).match(text, words, work)
    }
}
