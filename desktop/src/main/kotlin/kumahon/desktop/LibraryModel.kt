package kumahon.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chimahon.anilist.AniListClient
import chimahon.anilist.AniListLibraryEntry
import chimahon.anilist.AniListListFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

fun readLinks(file: File): Map<String, Long> =
    runCatching { JSONObject(file.readText()).let { o -> o.keys().asSequence().associateWith { o.getLong(it) } } }.getOrDefault(emptyMap())

class LibraryModel(
    dir: File,
    private val root: File,
    private val client: AniListClient,
    private val settings: DesktopSettings,
    private val places: PlaceStore,
    private val scope: CoroutineScope,
    private val check: suspend (String) -> String,
    private val now: () -> Long = System::currentTimeMillis,
    private val debounceMs: Long = 600,
) {
    private val file = AniListListFile(File(dir, "anilist/list.json"))
    private val linksFile = File(dir, "links.json")
    private val saved = file.load()
    private val saveLock = Any()
    private val io = Mutex()
    private val want = HashMap<Long, Int>()

    var entries by mutableStateOf(saved.entries.filterNot { it.format == AniListLibraryEntry.NOVEL })
    var refreshedAt by mutableStateOf(saved.refreshedAt)
    var refreshing by mutableStateOf(false)
    var offline by mutableStateOf(false)
    var series by mutableStateOf(emptyList<Series>())
    var links by mutableStateOf(readLinks(linksFile))
    var token by mutableStateOf(settings.anilistToken)
    var user by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)

    private var memo: List<PcTitle> = emptyList()
    private var memoKey: Array<Any?> = arrayOfNulls(4)

    fun titles(): List<PcTitle> {
        val key = arrayOf<Any?>(entries, series, links, places.version)
        if (memoKey[0] === key[0] && memoKey[1] === key[1] && memoKey[2] === key[2] && memoKey[3] == key[3]) return memo
        val l = links
        memo = Titles.build(entries, series, l) { places.last(it, l) }
        memoKey = key
        return memo
    }

    var importing by mutableStateOf(false)

    val folder get() = root

    val shared get() = settings.home

    fun scan() {
        listLibrary(root).let { if (it != series) series = it }
        readLinks(linksFile).let { if (it != links) links = it }
        token = settings.anilistToken
    }

    fun import(picked: List<File>, filesSeries: String) {
        if (importing) return
        importing = true
        scope.launch(Dispatchers.IO) {
            message = try {
                val all = planImport(picked, root.apply { mkdirs() }, filesSeries)
                val plan = all.filterNot { it.second.exists() }
                if (all.isEmpty()) "Nothing to import: pick .cbz, .zip, .cbr or .rar files, or a folder of them or of images."
                else if (plan.isEmpty()) "Those volumes are already in the library."
                else {
                    val n = runImport(plan, root)
                    scan()
                    "Imported ${plural(n, "volume")}"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                scan()
                "Import failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                importing = false
            }
        }
    }

    fun refresh() {
        if (refreshing) return
        refreshing = true
        scope.launch(Dispatchers.IO) {
            try {
                scan()
                if (token == null) return@launch
                val (id, _, name) = client.getCurrentUser()
                val list = AniListLibraryEntry.parseList(client.getMangaListCollection(id))
                entries = list
                refreshedAt = now()
                user = name
                offline = false
                persist()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                System.err.println("anilist list: $e")
                offline = true
            } finally {
                refreshing = false
            }
        }
    }

    private fun persist() {
        scope.launch(Dispatchers.IO) {
            try {
                synchronized(saveLock) { file.save(refreshedAt, entries) }
            } catch (e: Exception) {
                System.err.println("anilist list save: $e")
            }
        }
    }

    suspend fun login(pasted: String): String? {
        val t = kumahub.anilist.AniListLogin.token(pasted) ?: return "That does not look like the code AniList shows."
        val name = try {
            withContext(Dispatchers.IO) { check(t) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return "AniList did not accept that code. Copy it again, whole."
        }
        if (!settings.setAnilistToken(t)) return "Could not save the login: this PC's kumahon settings file is unreadable."
        token = t
        user = name
        refresh()
        return null
    }

    fun logout() {
        settings.logOutHere()
        token = null
        user = null
    }

    fun whoAmI() {
        if (token == null || user != null) return
        scope.launch(Dispatchers.IO) { runCatching { client.getCurrentUser().third }.getOrNull()?.let { user = it } }
    }

    fun link(seriesName: String, mediaId: Long) {
        linkSeries(linksFile, seriesName, mediaId)
        links = readLinks(linksFile)
    }

    suspend fun search(text: String) = client.searchTitles(text)

    private fun change(id: Long, f: (AniListLibraryEntry) -> AniListLibraryEntry) {
        entries = entries.map { if (it.mediaId == id) f(it) else it }
        persist()
    }

    fun raised(id: Long, volume: Int) = change(id) { it.copy(progressVolumes = maxOf(it.progressVolumes, volume)) }

    private suspend fun resync(id: Long) {
        val v = try { client.volumeEntry(id) } catch (e: CancellationException) { throw e } catch (e: Exception) { null } ?: return
        if (synchronized(want) { id in want }) return
        change(id) { it.copy(status = v.status.ifEmpty { it.status }, progressVolumes = v.volumes) }
    }

    fun reload(id: Long) {
        scope.launch(Dispatchers.IO) { io.withLock { resync(id) } }
    }

    fun setVolumes(id: Long, volumes: Int) {
        change(id) { it.copy(progressVolumes = volumes) }
        val start = synchronized(want) { (id !in want).also { want[id] = volumes } }
        if (!start) return
        scope.launch(Dispatchers.IO) {
            while (true) {
                delay(debounceMs)
                val v = synchronized(want) { want[id] } ?: break
                val ok = try {
                    io.withLock { client.saveVolumes(id, v, null, null) }
                    true
                } catch (e: CancellationException) {
                    synchronized(want) { want.remove(id) }
                    throw e
                } catch (e: Exception) {
                    false
                }
                if (synchronized(want) { (want[id] == v).also { if (it) want.remove(id) } }) {
                    if (!ok) {
                        message = "Could not save to AniList"
                        io.withLock { resync(id) }
                    }
                    break
                }
            }
        }
    }

    fun setStatus(id: Long, status: String) {
        change(id) { it.copy(status = status) }
        scope.launch(Dispatchers.IO) {
            try {
                io.withLock { client.saveVolumes(id, null, status, null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Could not save to AniList"
                io.withLock { resync(id) }
            }
        }
    }
}
