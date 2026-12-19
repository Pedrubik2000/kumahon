package chimahon.nearby

import java.io.File
import java.io.InputStream

interface LendNode {
    val name: String
    val isDirectory: Boolean
    val length: Long
    val lastModified: Long
    val file: File? get() = null
    fun children(): List<LendNode>
    fun open(): InputStream
}

class FileNode(override val file: File) : LendNode {
    override val name: String get() = file.name
    override val isDirectory: Boolean get() = file.isDirectory
    override val length: Long get() = file.length()
    override val lastModified: Long get() = file.lastModified()
    override fun children(): List<LendNode> = file.listFiles().orEmpty().map { FileNode(it) }
    override fun open(): InputStream = file.inputStream()
}
