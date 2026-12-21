package kumahon.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chimahon.download.Candidate
import chimahon.download.DeadLinkException
import chimahon.download.Fallback
import chimahon.download.PackFiles
import chimahon.download.PackLinks
import chimahon.download.RealDebridApi
import chimahon.download.RealDebridHooks
import chimahon.fetch.FetchFb
import chimahon.fetch.FetchJob
import chimahon.fetch.FetchQueue
import chimahon.fetch.FetchSpec
import chimahon.fetch.RdSources
import chimahon.fetch.TorrentHost
import chimahon.fetch.TorrentSession
import chimahon.fetch.TorrentUnavailable
import eu.kanade.tachiyomi.data.download.PackNames
import eu.kanade.tachiyomi.data.download.Shelf
import eu.kanade.tachiyomi.data.download.TorrentDownload
import eu.kanade.tachiyomi.source.online.all.VolumeLabels
import eu.kanade.tachiyomi.ui.browse.source.MangaImportUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kumahub.torrent.Magnet
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

const val NO_TOKEN = "Add your Real-Debrid token in kumahon on the tablet (Settings > Downloads): it syncs to this PC."

private class Stop(message: String) : Exception(message)

private class Opened(val input: InputStream, val size: Long, private val close: () -> Unit) : AutoCloseable {
    operator fun component1() = input
    operator fun component2() = size
    override fun close() {
        runCatching { input.close() }
        close.invoke()
    }
}

private class UserCancel : Exception("Cancelled")

fun folderFor(title: String) = MangaImportUtil.getSafeFolderName(title).trimEnd('.', ' ').ifBlank { "Untitled" }

const val OUR_PART = ".kumahon.part"

fun unpackDir(tmp: File, n: Int) = File(tmp, "unpacked/$n")

fun lands(ok: Boolean, placed: Boolean) = ok || placed

fun dropsRdTorrent(cancelled: Boolean, state: FetchJob.State) = cancelled || state == FetchJob.State.FAILED

fun targetFolder(t: PcTitle, links: Map<String, Long>): String {
    val e = t.entry
    return t.series?.name ?: freeFolder(folderFor(e?.romaji ?: e?.native ?: e?.english ?: "Untitled"), e?.mediaId ?: 0, links)
}

fun freeFolder(base: String, mediaId: Long, links: Map<String, Long>) =
    if (links[base]?.let { it != mediaId } == true) "$base ($mediaId)" else base

fun zipPages(pages: List<Pair<String, File>>, target: File) {
    val part = File(target.path + OUR_PART)
    ZipOutputStream(part.outputStream().buffered()).use { z ->
        z.setLevel(0)
        pages.sortedBy { it.first }.forEach { (name, f) -> z.putNextEntry(ZipEntry(name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
    }
    Files.move(part.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
}

fun moveInto(from: File, to: File) {
    val part = File(to.path + OUR_PART)
    part.delete()
    Files.move(from.toPath(), part.toPath(), StandardCopyOption.REPLACE_EXISTING)
    Files.move(part.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
}

private val KEPT = PackNames.IMAGES + PackNames.CHAPTERS + PackNames.BUNDLES

fun hasEmptyPage(files: List<Pair<String, File>>) = files.any { (name, file) ->
    name.substringAfterLast('.').lowercase() in KEPT && file.inputStream().use(PackNames::isBlank)
}

fun extractPages(bundle: File, nextDir: () -> File): Extracted {
    fun extract() = LibArchive.extract(bundle, nextDir().also { it.mkdirs() }) { _, _ -> true }
    val first = extract()
    return if (hasEmptyPage(first.files)) extract() else first
}

fun folderBytes(dir: File): Long = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

class FetchService(
    private val data: File,
    private val library: File,
    private val client: OkHttpClient,
    private val token: () -> String?,
    private val torrents: TorrentHost,
    private val scope: CoroutineScope,
    private val landed: (folder: String, mediaId: Long) -> Unit,
) {
    val queue = FetchQueue(File(data, "fetch-queue.json"))
    var tick by mutableStateOf(0)
        private set
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val cancelled = ConcurrentHashMap.newKeySet<String>()
    private val long = client.newBuilder().callTimeout(0, java.util.concurrent.TimeUnit.SECONDS).readTimeout(60, java.util.concurrent.TimeUnit.SECONDS).build()

    fun start() {
        scope.launch(Dispatchers.IO) {
            killStale(File(data, "torrents"))
            File(data, "torrents").deleteRecursively()
            File(data, "fetch-tmp").deleteRecursively()
            while (true) {
                try {
                    val job = queue.next()
                    if (job == null) {
                        val due = queue.due()
                        if (due == null) wake.receive() else withTimeoutOrNull((due - System.currentTimeMillis()).coerceAtLeast(500)) { wake.receive() }
                        continue
                    }
                    current = job.id
                    bump()
                    run(job)
                    bump()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    System.err.println("fetch: $e")
                    current?.let { queue.stall(it) }
                    delay(5_000)
                } finally {
                    current = null
                }
            }
        }
    }

    private fun bump() { tick++ }

    fun enqueue(mediaId: Long, title: String, folder: String, specs: List<FetchSpec>, onDevice: Boolean = false) {
        specs.forEach { s ->
            queue.add(
                FetchJob(UUID.randomUUID().toString(), mediaId, title, folder, s.volumes, s.source, s.link,
                    s.fallbacks.map { FetchFb(it.source, it.url, it.volumes.sorted()) }, onDevice, queuedAt = System.currentTimeMillis()),
            )
        }
        bump()
        wake.trySend(Unit)
    }

    fun retry(id: String) { queue.retry(id); bump(); wake.trySend(Unit) }

    fun cancel(id: String) {
        scope.launch(Dispatchers.IO) {
            val before = queue.jobs().firstOrNull { it.id == id }
            if (queue.removeIfNotRunning(id)) {
                File(data, "fetch-tmp/$id").deleteRecursively()
                before?.let { j -> safely("ended") { onEnded(j, emptyList(), true) } }
            } else if (queue.jobs().any { it.id == id }) {
                cancelled += id
                active?.takeIf { it.job.id == id }?.interrupt()
            }
            bump()
        }
    }

    @Volatile private var active: Run? = null
    @Volatile private var current: String? = null
    @Volatile var closing = false
    @Volatile var onEnded: (FetchJob, List<Int>, Boolean) -> Unit = { _, _, _ -> }

    fun hasToken() = !token().isNullOrBlank()

    private fun safely(what: String, block: () -> Unit) {
        try { block() } catch (e: Exception) { System.err.println("fetch: $what: $e") }
    }

    private suspend fun run(job: FetchJob) {
        val dir = File(library, job.folder)
        val existed = dir.isDirectory
        val run = Run(job, dir)
        active = run
        var ok = false
        var userCancelled = false
        try {
            val (delivered, missing, served) = run.go()
            if (missing.isEmpty()) {
                run.finished = true
                queue.done(job.id, delivered, served)
                ok = true
            } else {
                queue.fail(job.id, run.reason(missing), delivered, missing)
            }
        } catch (e: UserCancel) {
            userCancelled = true
            queue.remove(job.id)
        } catch (e: Stop) {
            safely("fail") { queue.fail(job.id, e.message.orEmpty(), final = true) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: TorrentUnavailable) {
            safely("fail") { queue.fail(job.id, e.message.orEmpty(), final = true) }
        } catch (e: DeadLinkException) {
            safely("fail") { queue.fail(job.id, if (e.stalled) e.message.orEmpty() else "Dead link: ${e.message}") }
        } catch (e: Exception) {
            safely("fail") {
                when {
                    job.id in cancelled -> queue.remove(job.id)
                    closing -> queue.update(job.id) { it.state = FetchJob.State.QUEUED }
                    else -> queue.fail(job.id, e.message ?: e.javaClass.simpleName)
                }
            }
        } finally {
            active = null
            run.clean(dropsRdTorrent(job.id in cancelled, job.state))
            cancelled -= job.id
            if (!existed && dir.list().isNullOrEmpty()) dir.delete()
        }
        if (userCancelled) safely("ended") { onEnded(job, emptyList(), true) }
        else if (job.state == FetchJob.State.DONE || job.state == FetchJob.State.FAILED) safely("ended") { onEnded(job, job.delivered, false) }
        if (lands(ok, run.placed())) safely("landed") { landed(job.folder, job.mediaId) }
    }

    private inner class Run(val job: FetchJob, val dir: File) {
        @Volatile var finished = false
        @Volatile private var live: AutoCloseable? = null
        private var rdKey: String? = null
        private val tmp = File(data, "fetch-tmp/${job.id}")
        private val parts = mutableListOf<File>()
        private var unpacked = 0
        private var placedCount = 0
        private val chapters = sortedMapOf<String, MutableList<Pair<String, File>>>()
        private val dead = mutableListOf<String>()
        private var session: TorrentSession? = null
        private val wanted = job.volumes.toSet()
        private lateinit var shelf: Shelf
        private val chaptersText = "It holds chapters, not volumes: nothing was added"

        private fun names() = dir.listFiles().orEmpty()
            .filter { f -> !f.name.startsWith('.') && (f.isDirectory || (f.extension.lowercase() in PackNames.CHAPTERS + PackNames.BUNDLES && f.length() > 0)) }
            .map { it.name }

        private fun here() = MangaImportUtil.volumeNumbers(job.folder, names())

        private fun sourceName(id: Long) = RdSources.byId(id)?.name ?: "source $id"

        fun reason(missing: Collection<Int>) = PackNames.missingReason(missing.toSet(), listOfNotNull(job.servedBy?.let(::sourceName)), dead.distinct())

        private fun check() { if (job.id in cancelled) throw UserCancel() }

        suspend fun go(): Triple<List<Int>, List<Int>, Long?> {
            dir.mkdirs()
            dir.listFiles { f -> f.name.endsWith(OUR_PART) }.orEmpty().forEach { it.delete() }
            if (wanted.isNotEmpty() && here().containsAll(wanted)) return Triple(wanted.sorted(), emptyList(), null)
            val candidates = listOf(Candidate(job.source, job.link, wanted)) + job.fallbacks.map { Candidate(it.source, it.url, it.volumes.toSet()) }
            val fallback = Fallback(candidates, wanted, links())
            val (first, resolved) = fallback.first()
            var served = candidates[first].source
            job.servedBy = served
            val title = MangaImportUtil.seriesTitle(resolved.first)
            val present = here()
            shelf = Shelf(job.folder, MangaImportUtil.japaneseStyle(names()), present, lone = null)
            fetch(resolved.second, title)
            val out = fallback.fill(first, { shelf.held.clear(); fetch(it.second, title) }, { PackNames.missingVolumes(wanted, shelf.written.keys, shelf.skipped, here()) })
            out.tried.lastOrNull()?.let { served = it }
            finishChapters()
            check()
            val missing = if (wanted.isEmpty()) emptySet() else PackNames.missingVolumes(wanted, shelf.written.keys, shelf.skipped, here())
            return Triple((wanted - missing).sorted(), missing.sorted(), served)
        }

        private fun links() = object : PackLinks {
            override suspend fun open(c: Candidate): PackFiles {
                check()
                job.servedBy = c.source
                job.step = "waiting"
                return filesOf(c.url)
            }

            override suspend fun dead(c: Candidate, e: DeadLinkException) { dead += sourceName(c.source) }

            override suspend fun learn(c: Candidate, promised: Set<Int>) {}

            override suspend fun status(text: String) { job.step = text; bump() }
        }

        private suspend fun filesOf(url: String): PackFiles {
            if (job.onDevice) return torrentFiles(url)
            val key = token()?.trim().orEmpty()
            if (key.isEmpty()) throw Stop(NO_TOKEN)
            rdKey = key
            val rd = RealDebridApi(client, key)
            if (!url.startsWith("magnet:")) return rd.linkFiles(url)
            val saved = job.rdTorrent
            val reuse = saved?.takeIf { job.rdLink == url && rd.torrentAlive(it) }
            if (saved != null && reuse == null) {
                runCatching { rd.deleteTorrent(saved) }
                queue.update(job.id) { it.rdTorrent = null; it.rdLink = null }
            }
            return rd.torrentFiles(url, object : RealDebridHooks {
                override fun checkCancelled() = check()
                override fun torrentAdded(id: String) { queue.update(job.id) { it.rdTorrent = id; it.rdLink = url } }
                override suspend fun status(text: String) { job.step = text; bump() }
            }, reuse)
        }

        private suspend fun torrentFiles(url: String): PackFiles {
            val magnet = Magnet.parse(url) ?: throw Stop("That is not a torrent link")
            val s = torrents.open(magnet, ::check)
            session = s
            val paths = s.files.map { it.name }
            if (wanted.isNotEmpty() && VolumeLabels.areChapters(paths)) throw Stop(chaptersText)
            val picked = TorrentDownload.wantedFiles(paths, wanted).toSet()
            if (picked.isEmpty()) throw IllegalStateException("This torrent does not have vol. ${wanted.sorted().joinToString()}")
            return magnet.hash to s.files.filter { it.name in picked }.map { it.name to "torrent:${it.idx}" }
        }

        private fun fetch(files: List<Pair<String, String>>, title: String) {
            files.forEachIndexed { i, (path, url) ->
                check()
                job.step = "downloading ${i + 1}/${files.size}"
                when (val spot = shelf.place(path, title) ?: return@forEachIndexed) {
                    is Shelf.Spot.InFolder -> {
                        val bundle = spot.name.substringAfterLast('.').lowercase() in PackNames.BUNDLES
                        val target = File(if (bundle) tmp else dir, spot.name)
                        if (!target.exists()) download(url, target)
                        if (bundle) unpack(target) else placedCount++
                    }
                    is Shelf.Spot.InChapter -> {
                        val target = File(tmp, "chapters/${folderFor(spot.chapter)}/${spot.name}")
                        download(url, target)
                        chapters.getOrPut(spot.chapter) { mutableListOf() } += spot.name to target
                    }
                }
            }
        }

        private fun unpack(bundle: File) {
            job.step = "unpacking"
            bump()
            val ex = try {
                extractPages(bundle) { unpackDir(tmp, unpacked++) }
            } catch (e: IllegalStateException) {
                throw Stop(if (bundle.extension.equals("7z", true)) "7z archives are not supported on this PC yet" else "Could not open ${bundle.name}: ${e.message}")
            } catch (e: UnsatisfiedLinkError) {
                throw Stop("The archive reader (archive.dll) is missing")
            }
            if (ex.tooBig) throw Stop("${bundle.name} is too big to unpack here")
            if (ex.cut || ex.failed.isNotEmpty()) throw IllegalStateException("${bundle.name}: the archive is damaged")
            if (hasEmptyPage(ex.files)) throw IllegalStateException("${bundle.name} came out with empty pages twice")
            val names = ex.files.map { it.first }
            if (wanted.isNotEmpty() && VolumeLabels.areChapters(names)) throw Stop(chaptersText)
            val seen = shelf.numberedSeen
            val unnumbered = mutableListOf<File>()
            ex.files.forEach { (entry, file) ->
                check()
                when (val spot = shelf.place(entry, bundle.nameWithoutExtension, inBundle = true)) {
                    null -> Unit
                    is Shelf.Spot.InFolder -> {
                        val target = File(dir, spot.name)
                        if (!target.exists()) {
                            val numbered = shelf.hasNumber(spot.name)
                            moveInto(file, target)
                            placedCount++
                            if (!numbered) unnumbered += target
                        }
                    }
                    is Shelf.Spot.InChapter -> chapters.getOrPut(spot.chapter) { mutableListOf() } += spot.name to file
                }
            }
            val numbered = shelf.numberedSeen > seen
            unnumbered.forEach { if (MangaImportUtil.isJunk(false, numbered, it.length())) it.delete() }
            bundle.delete()
        }

        private fun finishChapters() {
            chapters.forEach { (chapter, pages) ->
                val target = File(dir, "$chapter.cbz")
                if (!target.exists()) { zipPages(pages, target); placedCount++ }
            }
            chapters.clear()
        }

        private fun download(url: String, target: File) {
            target.parentFile.mkdirs()
            val part = File(target.path + OUR_PART).also { parts += it; it.delete() }
            open(url).use { opened ->
                live = opened
                val (input, size) = opened
                part.outputStream().buffered().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var last = 0L
                    job.bytes = 0
                    job.total = size
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - last >= 500) { last = now; check(); job.bytes = done; bump() }
                    }
                    job.bytes = done
                }
            }
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            parts -= part
        }

        private fun open(url: String): Opened {
            if (url.startsWith("torrent:")) {
                val s = session ?: error("The torrent is closed")
                val idx = url.removePrefix("torrent:").toInt()
                return Opened(s.open(idx), s.files.first { it.idx == idx }.size) {}
            }
            val r = (if (job.onDevice) long else client).newCall(Request.Builder().url(url).build()).execute()
            if (!r.isSuccessful) { r.close(); error("Download: HTTP ${r.code}") }
            return Opened(r.body.byteStream(), r.body.contentLength()) { r.close() }
        }

        fun placed() = placedCount > 0

        fun interrupt() {
            runCatching { live?.close() }
            runCatching { session?.close() }
        }

        fun clean(dropTorrent: Boolean) {
            live = null
            parts.forEach { runCatching { it.delete() } }
            runCatching { tmp.deleteRecursively() }
            runCatching { session?.close() }
            val id = job.rdTorrent
            val key = rdKey
            if (id != null && key != null && !finished && dropTorrent) {
                runCatching { RealDebridApi(client, key).deleteTorrent(id) }
                runCatching { queue.update(job.id) { it.rdTorrent = null } }
            }
        }
    }
}
