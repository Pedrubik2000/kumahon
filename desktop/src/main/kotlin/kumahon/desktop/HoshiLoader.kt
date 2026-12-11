package kumahon.desktop

import chimahon.HoshiNativeLoader
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

object HoshiLoader {
    private const val RESOURCE = "/native/hoshidicts_jni.dll"

    fun available(): Boolean = HoshiLoader::class.java.getResource(RESOURCE) != null

    fun install(dir: File) {
        HoshiNativeLoader.load = { System.load(extract(dir).absolutePath) }
    }

    private fun extract(dir: File): File = extractNative(dir, RESOURCE, "hoshidicts_jni", "run desktop/native/build.bat")
}

fun extractNative(dir: File, resource: String, base: String, hint: String): File {
    val bytes = checkNotNull(HoshiLoader::class.java.getResourceAsStream(resource)) { "$base.dll is not packaged: $hint" }.use { it.readBytes() }
    val tag = MessageDigest.getInstance("SHA-256").digest(bytes).take(6).joinToString("") { "%02x".format(it) }
    val file = File(dir, "native/$base-$tag.dll")
    if (file.exists() && file.length() == bytes.size.toLong()) return file
    file.parentFile.mkdirs()
    val part = File.createTempFile("$base-", ".part", file.parentFile)
    part.writeBytes(bytes)
    try {
        Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (e: Exception) {
        part.delete()
        if (!(file.exists() && file.length() == bytes.size.toLong())) throw e
    }
    return file
}
