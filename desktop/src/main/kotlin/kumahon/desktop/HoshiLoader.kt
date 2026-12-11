package kumahon.desktop

import chimahon.HoshiNativeLoader
import java.io.File
import java.security.MessageDigest

object HoshiLoader {
    private const val RESOURCE = "/native/hoshidicts_jni.dll"

    fun available(): Boolean = HoshiLoader::class.java.getResource(RESOURCE) != null

    fun install(dir: File) {
        HoshiNativeLoader.load = { System.load(extract(dir).absolutePath) }
    }

    private fun extract(dir: File): File {
        val bytes = checkNotNull(HoshiLoader::class.java.getResourceAsStream(RESOURCE)) {
            "hoshidicts_jni.dll is not packaged: run desktop\native\build.bat"
        }.use { it.readBytes() }
        val tag = MessageDigest.getInstance("SHA-256").digest(bytes).take(6).joinToString("") { "%02x".format(it) }
        val file = File(dir, "native/hoshidicts_jni-$tag.dll")
        if (!file.exists()) {
            file.parentFile.mkdirs()
            file.writeBytes(bytes)
        }
        return file
    }
}
