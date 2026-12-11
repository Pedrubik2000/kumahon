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

    private fun extract(dir: File): File {
        val bytes = checkNotNull(HoshiLoader::class.java.getResourceAsStream(RESOURCE)) {
            "hoshidicts_jni.dll is not packaged: run desktop\\native\\build.bat"
        }.use { it.readBytes() }
        val tag = MessageDigest.getInstance("SHA-256").digest(bytes).take(6).joinToString("") { "%02x".format(it) }
        val file = File(dir, "native/hoshidicts_jni-$tag.dll")
        if (file.exists() && file.length() == bytes.size.toLong()) return file
        file.parentFile.mkdirs()
        val part = File.createTempFile("hoshidicts_jni-", ".part", file.parentFile)
        part.writeBytes(bytes)
        try {
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: Exception) {
            part.delete()
            if (!(file.exists() && file.length() == bytes.size.toLong())) throw e
        }
        return file
    }
}
