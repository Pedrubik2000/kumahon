package kumahon.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

class CoverCache(private val dir: File, private val fetch: (String) -> ByteArray?, private val maxCovers: Int = 60) {
    private val memory = object : LinkedHashMap<String, ImageBitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>) = this.size > maxCovers
    }

    fun peek(url: String?): ImageBitmap? = url?.let { synchronized(memory) { memory[it] } }

    private fun fileOf(url: String) = File(dir, MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) })

    fun bytes(url: String): ByteArray? = try {
        val f = fileOf(url)
        if (f.isFile) f.readBytes() else {
            val got = fetch(url)?.takeIf { it.isNotEmpty() }
            if (got != null) {
                dir.mkdirs()
                val part = File(f.path + ".part")
                part.writeBytes(got)
                part.renameTo(f)
            }
            got
        }
    } catch (e: java.io.IOException) {
        null
    } catch (e: RuntimeException) {
        null
    }

    suspend fun load(url: String): ImageBitmap? {
        peek(url)?.let { return it }
        val raw = withContext(Dispatchers.IO) { bytes(url) } ?: return null
        val img = withContext(Dispatchers.Default) { runCatching { org.jetbrains.skia.Image.makeFromEncoded(raw).toComposeImageBitmap() }.getOrNull() } ?: run { fileOf(url).delete(); return null }
        synchronized(memory) { memory[url] = img }
        return img
    }

    companion object {
        fun http(dir: File, client: OkHttpClient = OkHttpClient()) = CoverCache(dir, { u ->
            client.newCall(Request.Builder().url(u).build()).execute().use { r -> if (r.isSuccessful) r.body.bytes() else null }
        })
    }
}

@Composable
fun Cover(covers: CoverCache?, url: String?, modifier: Modifier = Modifier) {
    val img by produceState(covers?.peek(url), url) { value = if (covers != null && url != null) covers.load(url) else null }
    Box(modifier.background(Look.soft)) {
        img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
