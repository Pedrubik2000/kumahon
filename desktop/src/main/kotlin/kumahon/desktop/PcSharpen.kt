package kumahon.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration

const val SHARPEN_HOST = "127.0.0.1:8805"
private const val KEEP_FILES = 400
private const val RETRY_MS = 60_000L

fun sharperWorth(width: Int, height: Int) = minOf(width, height) in 64..800 && width.toLong() * height <= 2_100_000

fun imageSize(bytes: ByteArray): Pair<Int, Int>? = runCatching {
    org.jetbrains.skia.Codec.makeFromData(org.jetbrains.skia.Data.makeFromBytes(bytes)).let { it.width to it.height }
}.getOrNull()?.takeIf { it.first > 0 && it.second > 0 }

private val sharpenClient by lazy {
    HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build()
}

fun sharpenOnThisPc(page: ByteArray): ByteArray {
    val req = HttpRequest.newBuilder(URI("http://$SHARPEN_HOST/sharpen?model=cugan-clean"))
        .timeout(Duration.ofMinutes(3))
        .POST(HttpRequest.BodyPublishers.ofByteArray(page))
        .build()
    val r = sharpenClient.send(req, HttpResponse.BodyHandlers.ofByteArray())
    check(r.statusCode() == 200) { "sharpen server answered ${r.statusCode()}" }
    return r.body()
}

class PcSharpen(private val dir: File, private val send: (ByteArray) -> ByteArray = ::sharpenOnThisPc, private val now: () -> Long = System::currentTimeMillis) {
    var ready by mutableStateOf(0)
        private set
    var failing by mutableStateOf(false)
        private set
    private var retryAt = 0L

    init {
        dir.listFiles { f -> f.name.endsWith(".jpg") }?.sortedByDescending { it.lastModified() }?.drop(KEEP_FILES)?.forEach { it.delete() }
    }

    private fun file(raw: ByteArray) = File(dir, MessageDigest.getInstance("SHA-256").digest(raw).joinToString("") { "%02x".format(it) } + ".jpg")

    fun copy(raw: ByteArray): ByteArray? = file(raw).takeIf { it.length() > 0 }?.readBytes()

    fun make(raw: ByteArray): Boolean {
        val f = file(raw)
        if (f.length() > 0 || now() < retryAt) return false
        val (w, h) = imageSize(raw) ?: return false
        if (!sharperWorth(w, h)) return false
        val out = runCatching { send(raw) }.onFailure {
            System.err.println("sharpen: $it")
            failing = true
            retryAt = now() + RETRY_MS
        }.getOrNull() ?: return false
        failing = false
        if (imageSize(out) == null) return false
        dir.mkdirs()
        val tmp = File(dir, f.name + ".part")
        tmp.writeBytes(out)
        if (!tmp.renameTo(f)) { tmp.delete(); return false }
        ready++
        return true
    }
}
