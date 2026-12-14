package kumahon.desktop

import chimahon.fetch.Magnet
import chimahon.fetch.NoTorrents
import chimahon.fetch.TorrentFile
import chimahon.fetch.TorrentHost
import chimahon.fetch.TorrentSession
import chimahon.fetch.TorrentStatus
import chimahon.fetch.TorrentUnavailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

fun torrsrvExe(data: File): File? =
    listOfNotNull(System.getenv("KUMAHON_TORRSRV")?.takeIf { it.isNotBlank() }?.let(::File), File(data, "torrsrv.exe")).firstOrNull { it.isFile }

fun isOurs(saved: String, command: String?, started: java.time.Instant?): Boolean {
    val lines = saved.lines()
    val bin = lines.getOrNull(0).orEmpty()
    val at = lines.getOrNull(1)?.toLongOrNull() ?: return false
    return bin.isNotEmpty() && command == bin && started?.toEpochMilli() == at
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
        val token = UUID.randomUUID().toString()
        val cmd = mutableListOf(bin.path, "-dir", dir.path, "-hash", magnet.hash, "-token", token, "-cap", CAP.toString())
        if (magnet.trackers.isNotEmpty()) cmd += listOf("-tr", magnet.trackers.joinToString(","))
        cmd += listOf("-upload", "50000", "-conns", "50")
        val process = try {
            ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw TorrentUnavailable(NoTorrents.UNAVAILABLE)
        }
        val stopper = object : () -> Unit {
            override fun invoke() {
                live.remove(this)
                process.destroyForcibly()
                runCatching { process.onExit().get(2, TimeUnit.SECONDS) }
                dir.deleteRecursively()
                File(scratch, "${process.pid()}.pid").delete()
            }
        }
        live += stopper
        File(scratch, "${process.pid()}.pid").writeText(bin.path + "\n" + (process.info().startInstant().orElse(null)?.toEpochMilli() ?: ""))
        fun stop() = stopper()
        try {
            val first = CompletableFuture<String?>()
            Thread {
                val reader = process.inputStream.bufferedReader()
                first.complete(runCatching { reader.readLine() }.getOrNull())
                runCatching { reader.forEachLine { } }
            }.apply { isDaemon = true; start() }
            val line = try { first.get(15, TimeUnit.SECONDS) } catch (e: Exception) { null }
            val port = line?.removePrefix("PORT")?.trim()?.toIntOrNull() ?: throw TorrentUnavailable("kumapie's torrent engine did not start")
            val base = "http://127.0.0.1:$port"
            val deadline = System.currentTimeMillis() + WAIT_MS
            var status: TorrentStatus
            while (true) {
                check()
                status = runCatching {
                    http.newCall(Request.Builder().url("$base/status?t=$token&files=1").build()).execute().use { TorrentStatus.parse(it.body.string()) }
                }.getOrNull() ?: TorrentStatus(false, 0, emptyList())
                if (status.ready && status.files.isNotEmpty()) break
                if (System.currentTimeMillis() > deadline) error("Nobody is sharing this torrent right now")
                delay(1_000)
            }
            object : TorrentSession {
                override val files: List<TorrentFile> = status.files
                override fun open(idx: Int): InputStream {
                    val r = http.newCall(Request.Builder().url("$base/stream?t=$token&idx=$idx&ra=$AHEAD").build()).execute()
                    if (!r.isSuccessful) { r.close(); error("The torrent engine answered HTTP ${r.code}") }
                    return r.body.byteStream()
                }
                override fun close() = stop()
            }
        } catch (e: Throwable) {
            stop()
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
