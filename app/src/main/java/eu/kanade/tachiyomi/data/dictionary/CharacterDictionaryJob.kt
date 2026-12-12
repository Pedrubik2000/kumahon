package eu.kanade.tachiyomi.data.dictionary

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import chimahon.DictionaryRepository
import chimahon.HoshiDicts
import chimahon.chardict.AndroidImages
import chimahon.chardict.CharacterDictionary
import kumahub.chardict.CharacterDictionaryBuilder
import chimahon.chardict.CharacterEntry
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.anilist.Anilist
import eu.kanade.tachiyomi.ui.dictionary.DictionaryPreferences
import eu.kanade.tachiyomi.util.system.setForegroundSafely
import eu.kanade.tachiyomi.util.system.workManager
import chimahon.ocr.KumapieColours
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tachiyomi.domain.track.interactor.GetTracks
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * kumahon's own character dictionaries (kumapie's `reading_characters.py` on the device): one small HIDDEN dictionary per work the
 * reader opened (AniList characters of the work and its prequels), built once, imported into a private folder
 * (filesDir/chardicts/<work>), never put in a profile. Deleted when the work is Completed or Dropped on AniList ([sweep]).
 * Scheduled a minute after a manga opens (debounce), on an unmetered network (portraits).
 */
class CharacterDictionaryJob(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext
        removeLegacy(app)
        if (!CharacterDictionary.enabled(app)) {
            if (!withContext(Dispatchers.IO) { OwnedChars.syncAll(app) }.failed) OwnedChars.markSynced(app)
            return Result.success()
        }
        sweep(app)
        val synced = withContext(Dispatchers.IO) { OwnedChars.syncAll(app) }
        val rebuild = synced.rebuild.filter { OwnedChars.due(app, it) }
        var ownedFailed = synced.failed || rebuild.size < synced.rebuild.size
        if (CharacterDictionary.pending(app).isEmpty() && rebuild.isEmpty()) {
            if (!ownedFailed) OwnedChars.markSynced(app)
            return Result.success()
        }
        // one build at a time: a REPLACEd job's blocking build may still be running; this one tries again later and touches nothing
        if (!running.compareAndSet(false, true)) return Result.retry()

        val mine = java.util.concurrent.atomic.AtomicReference("") // this job's own status text
        fun say(s: String) { mine.set(s); CharacterDictionary.setBuilding(app, s) }
        var failure: String? = null
        try {
            setForegroundSafely()
            CharacterDictionary.verify(app)
            val todo = CharacterDictionary.pending(app)
            for ((n, work) in todo.withIndex()) {
                if (!CharacterDictionary.enabled(app)) break
                if (n > 0) delay(1_000) // AniList's rate limit (the builder pauses between media)
                say("$work (${n + 1}/${todo.size})")
                val zip = File(app.cacheDir, "kumahon-characters-${System.currentTimeMillis()}.zip")
                val tmp = File(app.cacheDir, "chardict_import")
                try {
                    val built = withContext(Dispatchers.IO) {
                        CharacterDictionaryBuilder(
                            images = AndroidImages::download,
                            resizer = AndroidImages.resizer,
                            // a title of its own (the folder's name): every folder is open in one lookup session
                            title = CharacterDictionary.dirOf(app, work).name,
                            onProgress = { say("$work: $it") },
                        ).buildForTitles(listOf(work), zip)
                    }
                    CharacterDictionary.recordNotFound(app, built.notFound, built.resolved)
                    // not found: left alone for a week; a failed media or lookup: no folder, so the next job tries again
                    if (built.resolved.isEmpty()) {
                        if (built.notFound.isEmpty()) failure = built.error ?: built.unresolved.firstOrNull() ?: "could not fetch $work"
                        continue
                    }
                    withContext(NonCancellable + Dispatchers.IO) {
                        tmp.deleteRecursively()
                        tmp.mkdirs()
                        val r = HoshiDicts.importDictionary(zipPath = zip.absolutePath, outputDir = tmp.absolutePath)
                        val imported = tmp.listFiles()?.firstOrNull { it.isDirectory }
                        check(r.success && r.termCount > 0 && imported != null) { "import of $work failed" }
                        CharacterDictionary.install(app, work, imported, mine.get())
                    }
                    if (!withContext(Dispatchers.IO) { OwnedChars.keepAndImport(app, zip, work) }) ownedFailed = true
                    Log.i(TAG, "built $work: ${built.characters} characters from ${built.media.size} media")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "build of $work failed", e)
                    failure = e.message ?: e.toString()
                    ownedFailed = true
                } finally {
                    zip.delete()
                    tmp.deleteRecursively()
                }
            }
            for (work in rebuild) {
                if (!CharacterDictionary.enabled(app)) break
                if (OwnedChars.installed(work)) continue
                val zip = File(app.cacheDir, "kumahon-characters-${System.currentTimeMillis()}.zip")
                try {
                    val built = withContext(Dispatchers.IO) {
                        CharacterDictionaryBuilder(images = AndroidImages::download, resizer = AndroidImages.resizer, title = CharacterDictionary.dirOf(app, work).name, onProgress = { say("$work: $it") }).buildForTitles(listOf(work), zip)
                    }
                    val ok = built.resolved.isNotEmpty() && withContext(Dispatchers.IO) { OwnedChars.keepAndImport(app, zip, work) }
                    if (ok) OwnedChars.succeeded(app, work) else { OwnedChars.failed(app, work); ownedFailed = true }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    OwnedChars.failed(app, work)
                    ownedFailed = true
                    OwnedChars.sink(true, "chardict owned import ${OwnedChars.key(work)} failed: ${e.message ?: e}")
                } finally {
                    zip.delete()
                }
            }
            if (!ownedFailed) OwnedChars.markSynced(app)
            failure?.let { CharacterDictionary.setError(app, it) }
            return Result.success()
        } finally {
            CharacterDictionary.clearBuilding(app, mine.get()) // a newer job's "waiting" stays
            running.set(false)
            KumapieColours.clear() // faces asked meanwhile were answered empty
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, Notifications.CHANNEL_DICTIONARY_UPDATE)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Building the character dictionaries")
            .setOngoing(true)
            .build()
        return ForegroundInfo(
            Notifications.ID_CHARACTER_DICT_PROGRESS,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
    }

    companion object {
        private const val TAG = "CharacterDictionary"
        private val running = java.util.concurrent.atomic.AtomicBoolean(false)

        /** A minute from now, unmetered, and only when a work has no dictionary yet (or the old one is still to remove); a job already waiting or running is kept. */
        fun schedule(context: Context) {
            if (CharacterDictionary.legacyGone(context) && !CharacterDictionary.needsBuild(context) && !OwnedChars.needsSync(context)) return
            val request = OneTimeWorkRequestBuilder<CharacterDictionaryJob>()
                .addTag(TAG)
                .setInitialDelay(1, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build())
                .build()
            context.workManager.enqueueUniqueWork(TAG, ExistingWorkPolicy.KEEP, request)
        }

        /**
         * Works whose AniList tracker row says Completed or Dropped lose their folder (and leave the set); folders of works that
         * aged out of the set go too. No network: kumahon's own Track rows. Works the reader never matched to a manga are not checked.
         */
        suspend fun sweep(context: Context) = withContext(Dispatchers.IO) {
            val ids = CharacterDictionary.mangaIds(context)
            val tracks = Injekt.get<GetTracks>()
            for (work in CharacterDictionary.works(context)) {
                val id = ids[CharacterEntry.workKey(work)] ?: continue
                val done = tracks.await(id).any { it.trackerId == TrackerManager.ANILIST && (it.status == Anilist.COMPLETED || it.status == Anilist.DROPPED) }
                if (done) CharacterDictionary.finish(context, work)
            }
            CharacterDictionary.prune(context)
        }

        /**
         * Once: the combined "kumahon Characters (books & manga)" the job used to import is taken out of every profile (even when its
         * folder is gone) and its folders deleted. Only that exact title: a dictionary the user imported himself stays.
         */
        suspend fun removeLegacy(context: Context) {
            if (CharacterDictionary.legacyGone(context)) return
            val title = CharacterDictionary.TITLE
            val dictionaries = File(context.getExternalFilesDir(null), "dictionaries")
            run {
                CharacterDictionary.importing = true
                try {
                    withContext(NonCancellable + Dispatchers.IO) {
                        CharacterDictionary.release()
                        Injekt.get<DictionaryRepository>().close()
                        DictionaryImportMutex.withLock {
                            val store = Injekt.get<DictionaryPreferences>().profileStore
                            for (p in store.getProfiles()) {
                                if (title in p.dictionaryOrder || title in p.enabledDictionaries) {
                                    store.updateProfile(p.copy(dictionaryOrder = p.dictionaryOrder - title, enabledDictionaries = p.enabledDictionaries - title))
                                }
                            }
                            dictionaries.listFiles { f -> f.isDirectory }?.forEach { File(it, title).deleteRecursively() }
                        }
                    }
                } finally {
                    CharacterDictionary.importing = false
                }
            }
            CharacterDictionary.markLegacyGone(context)
        }
    }
}
