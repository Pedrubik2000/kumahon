package eu.kanade.tachiyomi.source.online.all

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import com.android.apksig.ApkVerifier
import dalvik.system.PathClassLoader
import eu.kanade.tachiyomi.source.SourceFactory
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.security.MessageDigest

internal data class PendingExtension(
    val file: File,
    val packageName: String,
    val version: String,
    val signer: String,
    val classes: List<String>,
    val code: Long,
)

internal data class ChapterExtension(
    val file: File,
    val sources: List<HttpSource>,
    val code: Long,
    val signer: String?,
    val version: String?,
) {
    val pkg get() = file.nameWithoutExtension
}

internal fun extensionClasses(pkg: String, api: String, names: String): List<String> {
    require(api in setOf("1.4", "1.6"))
    require(pkg.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")))
    return names.split(';').map {
        val name = it.trim()
        require(name.isNotEmpty())
        if (name.startsWith('.')) pkg + name else name
    }
}

internal object ChapterExtensions {
    private val entries = MutableStateFlow<List<ChapterExtension>>(emptyList())
    val installed = entries.asStateFlow()
    private lateinit var reserved: Set<Long>
    private var ranking = emptyList<String>()
    private lateinit var publish: (List<HttpSource>) -> Unit

    private fun directory(context: Context) = File(context.noBackupFilesDir, "chapter-extensions")

    fun prepare(context: Context, uri: Uri) =
        requireNotNull(context.contentResolver.openInputStream(uri)).use { prepare(context, it) }

    fun prepare(context: Context, input: java.io.InputStream): PendingExtension {
        val file = File.createTempFile("chapter-", ".apk", context.cacheDir)
        try {
            file.outputStream().use { output ->
                check(file.setReadOnly())
                val buffer = ByteArray(65536)
                var total = 0
                while (true) {
                    val size = input.read(buffer)
                    if (size < 0) break
                    total += size
                    require(total <= 64 * 1024 * 1024)
                    output.write(buffer, 0, size)
                }
            }
            val apk = inspect(context, file)
            val result = ApkVerifier.Builder(file).setMinCheckedPlatformVersion(android.os.Build.VERSION.SDK_INT).build().verify()
            require(result.isVerified)
            require(digest(result.signerCertificates.single().encoded) == apk.signer)
            return apk
        } catch (e: Throwable) {
            file.delete()
            throw e
        }
    }

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }

    @Suppress("DEPRECATION")
    private fun inspect(context: Context, file: File): PendingExtension {
        val flags = PackageManager.GET_CONFIGURATIONS or PackageManager.GET_META_DATA or PackageManager.GET_SIGNATURES
        val info = requireNotNull(context.packageManager.getPackageArchiveInfo(file.path, flags))
        require(info.reqFeatures.orEmpty().any { it.name == "tachiyomi.extension" })
        val meta = requireNotNull(info.applicationInfo?.metaData)
        val version = requireNotNull(info.versionName)
        val api = meta.getFloat("tachiyomix.extensionLib").takeIf { it > 0 }?.toString()
            ?: version.substringBeforeLast('.')
        val classes = extensionClasses(info.packageName, api, requireNotNull(meta.getString("tachiyomi.extension.class")))
        val signature = requireNotNull(info.signatures?.singleOrNull())
        return PendingExtension(file, info.packageName, version, digest(signature.toByteArray()), classes, info.versionCode.toLong())
    }

    private fun load(context: Context, apk: PendingExtension, replacing: ChapterExtension? = null): List<HttpSource> {
        val loader = PathClassLoader(apk.file.path, context.classLoader)
        val sources = apk.classes.flatMap { name ->
            val type = loader.loadClass(name)
            require(type.classLoader === loader)
            when (val item = type.getDeclaredConstructor().newInstance()) {
                is HttpSource -> listOf(item)
                is SourceFactory -> item.createSources().filterIsInstance<HttpSource>()
                else -> emptyList()
            }
        }
        require(sources.isNotEmpty())
        val others = entries.value.filter { it !== replacing }.flatMap { it.sources }
        val ids = (reserved + others.map { it.id }).toMutableSet()
        val names = others.map { it.chapterName }.toMutableSet()
        sources.forEach {
            require(it.id > 0 && ids.add(it.id))
            require(it.name.isNotBlank() && '\n' !in it.chapterName && names.add(it.chapterName))
        }
        return sources
    }

    private fun update(next: List<ChapterExtension>) {
        val ranked = next.sortedBy { ranking.indexOf(it.pkg).takeIf { rank -> rank >= 0 } ?: Int.MAX_VALUE }
        publish(ranked.flatMap { it.sources })
        entries.value = ranked
    }

    @Synchronized
    fun rank(items: List<CatalogItem>) {
        ranking = items.map { it.pkg }
        update(entries.value)
    }

    @Synchronized
    fun start(context: Context, reservedIds: Set<Long>, onChange: (List<HttpSource>) -> Unit) {
        reserved = reservedIds
        ranking = ChapterCatalog.cached(context, ChapterCatalog.bundled(context)).map { it.pkg }
        publish = onChange
        update(emptyList())
        directory(context).listFiles().orEmpty().filter { it.extension == "apk" }.sortedBy { it.name }.forEach { file ->
            val apk = runCatching { inspect(context, file) }.getOrNull()
            val sources = try {
                load(context, requireNotNull(apk))
            } catch (_: Exception) {
                emptyList()
            } catch (_: LinkageError) {
                emptyList()
            }
            update(entries.value + ChapterExtension(file, sources, apk?.code ?: 0, apk?.signer, apk?.version))
        }
    }

    @Synchronized
    fun install(context: Context, apk: PendingExtension, item: CatalogItem? = null, replacing: ChapterExtension? = null) {
        val dir = directory(context).apply { mkdirs() }
        val target = File(dir, apk.packageName + ".apk")
        if (replacing == null) {
            require(!target.exists())
        } else {
            require(item != null && replacing.file == target && entries.value.any { it === replacing })
            require(replacing.signer == apk.signer && replacing.code < apk.code)
        }
        val sources = load(context, apk, replacing)
        if (item != null) {
            val source = sources.single()
            require(source.id == item.sourceId && source.chapterName == item.name) {
                "Expected ${item.name} ${item.sourceId}, received ${source.chapterName} ${source.id}"
            }
        }
        val entry = ChapterExtension(target, sources, apk.code, apk.signer, apk.version)
        val next = if (replacing == null) entries.value + entry else entries.value.map { if (it === replacing) entry else it }
        check(apk.file.renameTo(target))
        update(next)
    }

    @Synchronized
    fun remove(entry: ChapterExtension) {
        check(entry.file.delete())
        update(entries.value - entry)
    }
}
