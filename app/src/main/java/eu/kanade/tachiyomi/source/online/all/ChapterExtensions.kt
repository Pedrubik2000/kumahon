package eu.kanade.tachiyomi.source.online.all

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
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
)

internal data class ChapterExtension(val file: File, val sources: List<HttpSource>)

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
    private lateinit var publish: (List<HttpSource>) -> Unit

    private fun directory(context: Context) = File(context.noBackupFilesDir, "chapter-extensions")

    fun prepare(context: Context, uri: Uri): PendingExtension {
        val file = File.createTempFile("chapter-", ".apk", context.cacheDir)
        try {
            requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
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
            }
            return inspect(context, file)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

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
        val signer = MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return PendingExtension(file, info.packageName, version, signer, classes)
    }

    private fun load(context: Context, apk: PendingExtension): List<HttpSource> {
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
        val ids = (reserved + chapterSources.map { it.id }).toMutableSet()
        val names = chapterSources.map { it.chapterName }.toMutableSet()
        sources.forEach {
            require(it.id > 0 && ids.add(it.id))
            require(it.name.isNotBlank() && '\n' !in it.chapterName && names.add(it.chapterName))
        }
        return sources
    }

    private fun update(next: List<ChapterExtension>) {
        publish(next.flatMap { it.sources })
        entries.value = next
    }

    @Synchronized
    fun start(context: Context, reservedIds: Set<Long>, onChange: (List<HttpSource>) -> Unit) {
        reserved = reservedIds
        publish = onChange
        update(emptyList())
        directory(context).listFiles().orEmpty().filter { it.extension == "apk" }.sortedBy { it.name }.forEach { file ->
            val sources = try {
                load(context, inspect(context, file))
            } catch (_: Exception) {
                emptyList()
            } catch (_: LinkageError) {
                emptyList()
            }
            update(entries.value + ChapterExtension(file, sources))
        }
    }

    @Synchronized
    fun install(context: Context, apk: PendingExtension) {
        val dir = directory(context).apply { mkdirs() }
        val target = File(dir, apk.packageName + ".apk")
        require(!target.exists())
        val sources = load(context, apk)
        check(apk.file.renameTo(target))
        update(entries.value + ChapterExtension(target, sources))
    }

    @Synchronized
    fun remove(entry: ChapterExtension) {
        check(entry.file.delete())
        update(entries.value - entry)
    }
}
