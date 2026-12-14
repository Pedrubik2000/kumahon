package kumahon.desktop

import chimahon.fetch.NoTorrents
import chimahon.fetch.TorrentFile
import chimahon.fetch.TorrentHost
import chimahon.fetch.TorrentSession
import chimahon.fetch.TorrentStatus
import chimahon.fetch.TorrentUnavailable
import kotlinx.coroutines.Dispatchers
import kumahub.torrent.Magnet
import kumahub.torrent.TorrSrv
import kumahub.torrent.TorrSrvException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.util.concurrent.TimeUnit

fun torrsrvExe(data: File): File? =
    listOfNotNull(
        System.getenv("KUMAHON_TORRSRV")?.takeIf { it.isNotBlank() }?.let(::File),
        System.getProperty("compose.application.resources.dir")?.let { File(it, "torrsrv.exe") },
        File(data, "torrsrv.exe"),
    ).firstOrNull { it.isFile }

fun isOurs(saved: String, command: String?, started: java.time.Instant?): Boolean {
    val lines = saved.lines()
    val bin = lines.getOrNull(0).orEmpty()
    val at = lines.getOrNull(1)?.toLongOrNull() ?: return false
    return bin.isNotEmpty() && command != null && File(command).path.equals(File(bin).path, ignoreCase = true) && started?.toEpochMilli() == at
}

fun killStale(scratch: File) {
    scratch.listFiles { f -> f.extension == "pid" }.orEmpty().forEach { f ->
        f.nameWithoutExtension.toLongOrNull()?.let { pid ->
            ProcessHandle.of(pid).ifPresent { h ->
                val info = h.info()
                if (isOurs(runCatching { f.readText() }.getOrDefault(""), info.command().orElse(null), info.startInstant().orElse(null))) {
                    h.destroyForcibly()
                    runCatching { h.onExit().get(2, TimeUnit.SECONDS) }
                }
            }
        }
    }
}

class TorrsrvHost(private val exe: () -> File?, private val scratch: File, client: OkHttpClient) : TorrentHost {
    private val live = java.util.concurrent.ConcurrentHashMap.newKeySet<() -> Unit>()
    private val http = client.newBuilder().callTimeout(0, TimeUnit.SECONDS).readTimeout(3, TimeUnit.MINUTES).build()

    override suspend fun open(magnet: Magnet, check: () -> Unit): TorrentSession = withContext(Dispatchers.IO) {
        val bin = exe() ?: throw TorrentUnavailable(NoTorrents.UNAVAILABLE)
        scratch.mkdirs()
        val dir = Files.createTempDirectory(scratch.toPath(), "t").toFile()
        val before = ProcessHandle.current().children().map { it.pid() }.toList().toSet()
        val srv = try {
            TorrSrv.start(bin, dir, magnet.hash, magnet.trackers, CAP, File(scratch, "torrsrv.log"))
        } catch (e: TorrSrvException) {
            dir.deleteRecursively()
            throw TorrentUnavailable("The torrent engine did not start")
        } catch (e: IOException) {
            dir.deleteRecursively()
            throw TorrentUnavailable(NoTorrents.UNAVAILABLE)
        }
        val handle = ProcessHandle.current().children().toList().firstOrNull { it.pid() !in before }
        val pidFile = handle?.let { File(scratch, "${it.pid()}.pid") }
        pidFile?.writeText(File(bin.path).absolutePath + "\n" + (handle.info().startInstant().orElse(null)?.toEpochMilli() ?: ""))
        val stopper = object : () -> Unit {
            override fun invoke() {
                live.remove(this)
                srv.stop()
                pidFile?.delete()
            }
        }
        live += stopper
        try {
            val deadline = System.currentTimeMillis() + WAIT_MS
            var status: TorrentStatus
            while (true) {
                check()
                if (!srv.alive) error("The torrent engine stopped")
                status = runCatching { TorrentStatus.parse(srv.status(true).toString()) }.getOrNull() ?: TorrentStatus(false, 0, emptyList())
                if (status.ready && status.files.isNotEmpty()) break
                if (System.currentTimeMillis() > deadline) error("Nobody is sharing this torrent right now")
                delay(1_000)
            }
            object : TorrentSession {
                override val files: List<TorrentFile> = status.files
                override fun open(idx: Int): InputStream {
                    val r = http.newCall(Request.Builder().url(srv.url(idx, AHEAD.toLong())).build()).execute()
                    if (!r.isSuccessful) { r.close(); error("The torrent engine answered HTTP ${r.code}") }
                    return r.body.byteStream()
                }
                override fun close() = stopper()
            }
        } catch (e: Throwable) {
            stopper()
            throw e
        }
    }

    fun stopAll() { live.toList().forEach { it() } }

    companion object {
        const val CAP = 200L * 1024 * 1024
        const val AHEAD = 16 * 1024 * 1024
        const val WAIT_MS = 120_000L
    }
}
