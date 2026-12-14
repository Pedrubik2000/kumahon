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
import kotlinx.coroutines.launch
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
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val file = AniListListFile(File(dir, "anilist/list.json"))
    private val linksFile = File(dir, "links.json")
    private val saved = file.load()

    var entries by mutableStateOf(saved.entries.filterNot { it.format == AniListLibraryEntry.NOVEL })
    var refreshedAt by mutableStateOf(saved.refreshedAt)
    var refreshing by mutableStateOf(false)
    var offline by mutableStateOf(false)
    var series by mutableStateOf(emptyList<Series>())
    var links by mutableStateOf(readLinks(linksFile))
    var token by mutableStateOf(settings.anilistToken)
    var user by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)

    fun titles(): List<PcTitle> = Titles.build(entries, series, links, places::last)

    fun scan() {
        series = listLibrary(root)
        links = readLinks(linksFile)
        token = settings.anilistToken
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
                file.save(now(), list)
                entries = list
                refreshedAt = now()
                user = name
                offline = false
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

    suspend fun login(pasted: String): String? {
        val t = kumahub.anilist.AniListLogin.token(pasted) ?: return "That does not look like the code AniList shows."
        val old = settings.anilistToken
        settings.setAnilistToken(t)
        val name = try {
            withContext(Dispatchers.IO) { client.getCurrentUser().third }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            settings.setAnilistToken(old)
            return "AniList did not accept that code. Copy it again, whole."
        }
        token = t
        user = name
        refresh()
        return null
    }

    fun logout() {
        settings.setAnilistToken(null)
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

    private fun replace(entry: AniListLibraryEntry) {
        entries = entries.map { if (it.mediaId == entry.mediaId) entry else it }
        scope.launch(Dispatchers.IO) { runCatching { file.save(refreshedAt, entries) } }
    }

    fun setVolumes(entry: AniListLibraryEntry, volumes: Int) = save(entry, entry.copy(progressVolumes = volumes)) {
        client.saveVolumes(entry.mediaId, volumes, null, null)
    }

    fun setStatus(entry: AniListLibraryEntry, status: String) = save(entry, entry.copy(status = status)) {
        client.saveVolumes(entry.mediaId, entry.progressVolumes, status, null)
    }

    private fun save(old: AniListLibraryEntry, new: AniListLibraryEntry, send: suspend () -> Unit) {
        replace(new)
        scope.launch(Dispatchers.IO) {
            try {
                send()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                replace(old)
                message = "Could not save to AniList"
            }
        }
    }
}
