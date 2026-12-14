package kumahon.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chimahon.anilist.AniListLibraryEntry
import chimahon.fetch.RdSource
import chimahon.fetch.RdSources
import eu.kanade.tachiyomi.data.coverage.Coverage
import eu.kanade.tachiyomi.data.coverage.CoverageMatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class SourcesModel(private val dir: File, private val client: OkHttpClient, private val scope: CoroutineScope, private val now: () -> Long = System::currentTimeMillis) {
    private val json = Json { ignoreUnknownKeys = true }
    private val gate = Semaphore(3)
    private val asked = HashSet<Long>()
    private val ioLock = Any()
    var covered by mutableStateOf(emptyMap<Long, List<Coverage>>())
        private set
    var loading by mutableStateOf(emptySet<Long>())
        private set

    private fun file(id: Long) = File(dir, "coverage/$id.json")

    private fun read(id: Long): List<Coverage> =
        runCatching { json.decodeFromString<List<Coverage>>(file(id).readText()) }.getOrDefault(emptyList())

    private fun write(id: Long, list: List<Coverage>) {
        val f = file(id)
        f.parentFile.mkdirs()
        val part = File(f.path + ".part")
        part.writeText(json.encodeToString(list))
        Files.move(part.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    fun of(id: Long): List<Coverage> = CoverageMatch.ordered(covered[id].orEmpty(), RdSources.all.map { it.id })

    fun load(e: AniListLibraryEntry, force: Boolean = false) {
        synchronized(this) {
            if (!force && !asked.add(e.mediaId)) return
            loading = loading + e.mediaId
        }
        scope.launch(Dispatchers.IO) { gather(e, force) }
    }

    suspend fun fresh(e: AniListLibraryEntry, force: Boolean = false): List<Coverage> {
        synchronized(this) { loading = loading + e.mediaId }
        withContext(Dispatchers.IO) { gather(e, force) }
        return of(e.mediaId)
    }

    private suspend fun gather(e: AniListLibraryEntry, force: Boolean) {
        try {
            val cached = if (force) emptyList() else read(e.mediaId).filter { now() - it.fetchedAt < TTL }
            synchronized(this) { covered = covered + (e.mediaId to cached) }
            val missing = RdSources.all.filter { s -> cached.none { it.sourceId == s.id } }
            coroutineScope { missing.map { s -> launch { val c = gate.withPermit { ask(e, s) }; add(e.mediaId, c) } }.forEach { it.join() } }
        } finally {
            synchronized(this) { loading = loading - e.mediaId }
        }
    }

    private fun add(id: Long, c: Coverage) {
        synchronized(this) {
            covered = covered + (id to (covered[id].orEmpty().filter { it.sourceId != c.sourceId } + c))
        }
        if (c.state == Coverage.State.FOUND || c.state == Coverage.State.NOT_FOUND) {
            synchronized(ioLock) { runCatching { write(id, (read(id).filter { it.sourceId != c.sourceId }) + c) } }
        }
    }

    private fun ask(e: AniListLibraryEntry, s: RdSource): Coverage {
        val base = Coverage(s.id, s.name, Coverage.State.NOT_FOUND, fetchedAt = now())
        return try {
            val posts = listOfNotNull(e.native, e.romaji).distinct().firstNotNullOfOrNull { q ->
                s.search(client, q).filter { CoverageMatch.matches(e.titles, it.title) }.ifEmpty { null }
            } ?: return base
            val used = posts.take(MAX_POSTS)
            CoverageMatch.assemble(base, e.titles, posts.first().title, posts.first().url.substringBefore('#'), used.map { s.files(client, it) }, emptyMap())
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            val gated = ex.message?.let { "HTTP 403" in it || "HTTP 503" in it } == true
            base.copy(state = if (gated) Coverage.State.NEEDS_VISIT else Coverage.State.ERROR, message = ex.message ?: ex.javaClass.simpleName)
        }
    }

    companion object {
        const val TTL = 24 * 60 * 60 * 1000L
        const val MAX_POSTS = 5
    }
}
