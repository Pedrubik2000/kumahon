package eu.kanade.tachiyomi.source.online.all

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit

internal data class CatalogItem(
    val name: String,
    val pkg: String,
    val version: String,
    val code: Long,
    val url: String,
    val sourceId: Long,
)

internal object ChapterCatalog {
    const val key = "9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2"
    private const val index = "https://raw.githubusercontent.com/Pedrubik2000/kumahon-extensions/repo/index.json"
    private const val releases = "https://github.com/keiyoushi/extensions/releases/download/"
    private val client by lazy { OkHttpClient.Builder().callTimeout(45, TimeUnit.SECONDS).build() }
    private fun cache(context: Context) = File(context.noBackupFilesDir, "chapter-catalog.json")

    fun bundled(context: Context) = context.assets.open("chapter-catalog.json").bufferedReader().use { parse(it.readText()) }

    private fun parse(text: String): List<CatalogItem> {
        val root = JSONObject(text)
        require(root.getString("signingKey") == key)
        val extensions = root.getJSONObject("extensionList").getJSONArray("extensions")
        return List(extensions.length()) { i ->
            val item = extensions.getJSONObject(i)
            val sources = item.getJSONArray("sources")
            require(sources.length() == 1 && sources.getJSONObject(0).getString("language") == "ja")
            val url = item.getJSONObject("resources").getString("apkUrl")
            require(url.startsWith(releases) && url.endsWith(".apk"))
            CatalogItem(
                item.getString("name"), item.getString("packageName"), item.getString("versionName"),
                item.getString("versionCode").toLong(), url, sources.getJSONObject(0).getString("id").toLong(),
            )
        }
    }

    private fun filtered(text: String, allowed: List<CatalogItem>): List<CatalogItem> {
        val entries = parse(text)
        require(entries.isNotEmpty() && entries.distinctBy { it.pkg }.size == entries.size)
        return entries.map { entry ->
            val original = allowed.single { it.pkg == entry.pkg }
            require(entry.sourceId == original.sourceId && entry.name == original.name && entry.code >= original.code)
            entry
        }
    }

    fun cached(context: Context, allowed: List<CatalogItem>) =
        runCatching { filtered(cache(context).readText(), allowed) }.getOrDefault(allowed)

    private fun <T> fetch(url: String, read: (InputStream) -> T): T {
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            check(response.isSuccessful && response.request.url.isHttps)
            return read(response.body.byteStream())
        }
    }

    fun refresh(context: Context, allowed: List<CatalogItem>): List<CatalogItem> {
        val text = fetch(index) { input ->
            val bytes = ByteArray(128 * 1024)
            var count = 0
            while (count < bytes.size) {
                val n = input.read(bytes, count, bytes.size - count)
                if (n < 0) break
                count += n
            }
            require(count < bytes.size)
            String(bytes, 0, count, Charsets.UTF_8)
        }
        val next = filtered(text, allowed)
        val file = File.createTempFile("catalog", ".tmp", context.noBackupFilesDir)
        try {
            file.writeText(text)
            check(file.renameTo(cache(context)))
        } finally {
            file.delete()
        }
        return next
    }

    fun install(context: Context, item: CatalogItem, replacing: ChapterExtension?) {
        val apk = fetch(item.url) { ChapterExtensions.prepare(context, it) }
        try {
            require(apk.packageName == item.pkg && apk.signer == key)
            require(apk.version == item.version && apk.code == item.code)
            ChapterExtensions.install(context, apk, item, replacing)
        } finally {
            apk.file.delete()
        }
    }
}
