package eu.kanade.tachiyomi.data.download

import com.hippo.unifile.UniFile
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class PackWriterTest {

    @TempDir
    lateinit var tmp: File

    private class FakeArchive(private val files: List<Pair<String, ByteArray>>) : PackArchive {
        override fun names() = files.map { it.first }
        override fun entries(block: (name: String, data: java.io.InputStream) -> Unit): Boolean {
            files.forEach { (name, bytes) -> block(name, bytes.inputStream()) }
            return false
        }
    }

    private fun folder(vararg files: String): UniFile {
        files.forEach { File(tmp, it).apply { parentFile.mkdirs() }.writeBytes(ByteArray(10)) }
        return UniFile.fromFile(tmp)!!
    }

    private fun names() = tmp.list()!!.sorted()

    @Test
    fun `a pack adds its new volumes, skips one already here and drops an ad without a number`() {
        val dir = folder("第01巻.cbz", "pack.rar")
        val writer = PackWriter {}
        writer.shelf = Shelf("Title", japanese = true, present = setOf(1))
        val archive = FakeArchive(
            listOf(
                "Title 第01巻.cbz" to ByteArray(500) { 1 },
                "Title 第02巻.cbz" to ByteArray(500) { 1 },
                "ad.cbz" to ByteArray(5) { 1 },
            ),
        )
        writer.unpack(dir.findFile("pack.rar")!!, dir, archive, volumesWanted = true)
        names() shouldBe listOf("第01巻.cbz", "第02巻.cbz")
        File(tmp, "第01巻.cbz").length() shouldBe 10
        writer.shelf.skipped.toList() shouldBe listOf(1)
    }

    @Test
    fun `a pack of chapters writes nothing and is deleted`() {
        val dir = folder("pack.rar")
        val writer = PackWriter {}
        writer.shelf = Shelf("Title")
        val archive = FakeArchive(listOf("Title ch.12.zip" to ByteArray(500) { 1 }, "Title ch.13.zip" to ByteArray(500) { 1 }))
        shouldThrow<ChaptersException> { writer.unpack(dir.findFile("pack.rar")!!, dir, archive, volumesWanted = true) }
        names() shouldBe emptyList()
    }

    @Test
    fun `a killed run's part file is replaced and a failed write leaves no part`() {
        val dir = folder("第03巻.cbz.part")
        val writer = PackWriter {}
        writer.save(dir, "第03巻.cbz") { it.write(ByteArray(7)) }!!.name shouldBe "第03巻.cbz"
        names() shouldBe listOf("第03巻.cbz")
        writer.save(dir, "第03巻.cbz") { error("not written twice") } shouldBe null
        shouldThrow<IllegalStateException> { writer.save(dir, "第04巻.cbz") { error("network gone") } }
        names() shouldBe listOf("第03巻.cbz")
    }

    @Test
    fun `undo removes what this run wrote and the chapter folders it made, nothing older`() {
        val dir = folder("第01巻.cbz", "第02巻/001.jpg")
        val writer = PackWriter {}
        writer.shelf = Shelf("Title", japanese = true)
        val (pages, page) = writer.target(dir, "Pack/Title 第05巻/001.jpg", "Pack", inBundle = true)!!
        writer.save(pages, page) { it.write(ByteArray(3)) }
        val (old, oldPage) = writer.target(dir, "Pack/Title 第02巻/002.jpg", "Pack", inBundle = true)!!
        writer.save(old, oldPage) { it.write(ByteArray(3)) }
        names() shouldBe listOf("第01巻.cbz", "第02巻", "第05巻")
        writer.undo(createdSeries = null)
        names() shouldBe listOf("第01巻.cbz", "第02巻")
        File(tmp, "第02巻").list()!!.toList() shouldBe listOf("001.jpg")
    }

    @Test
    fun `a cancel between entries stops the unpack`() {
        val dir = folder("pack.rar")
        var entries = 0
        val writer = PackWriter { if (entries++ == 1) throw IllegalStateException("cancelled") }
        writer.shelf = Shelf("Title", japanese = true)
        val archive = FakeArchive(listOf("Title 第01巻.cbz" to ByteArray(500) { 1 }, "Title 第02巻.cbz" to ByteArray(500) { 1 }))
        shouldThrow<IllegalStateException> { writer.unpack(dir.findFile("pack.rar")!!, dir, archive, volumesWanted = false) }
        names() shouldBe listOf("pack.rar", "第01巻.cbz")
    }

    private class FlakyArchive(private val blankRuns: Int) : PackArchive {
        var runs = 0
        override fun names() = listOf("Title 第01巻/001.jpg", "Title 第01巻/002.jpg", "Title 第02巻/001.jpg")
        override fun entries(block: (name: String, data: java.io.InputStream) -> Unit): Boolean {
            val bad = runs++ < blankRuns
            names().forEach { block(it, (if (bad && it.endsWith("第01巻/002.jpg")) ByteArray(100) else ByteArray(100) { 1 }).inputStream()) }
            return false
        }
    }

    @Test
    fun `a page that comes out empty is unpacked again`() {
        val dir = folder("pack.rar")
        val writer = PackWriter {}
        writer.shelf = Shelf("Title", japanese = true)
        val archive = FlakyArchive(blankRuns = 1)
        writer.unpack(dir.findFile("pack.rar")!!, dir, archive, volumesWanted = true)
        archive.runs shouldBe 2
        names() shouldBe listOf("第01巻", "第02巻")
        File(tmp, "第01巻").list()!!.sorted() shouldBe listOf("001.jpg", "002.jpg")
        File(tmp, "第01巻/002.jpg").readBytes().all { it == 1.toByte() } shouldBe true
        writer.blank.toList() shouldBe emptyList()
        writer.shelf.written.keys shouldBe setOf(1, 2)
    }

    @Test
    fun `a volume with empty pages twice is not kept, the others are`() {
        val dir = folder("pack.rar")
        val writer = PackWriter {}
        writer.shelf = Shelf("Title", japanese = true)
        writer.unpack(dir.findFile("pack.rar")!!, dir, FlakyArchive(blankRuns = 2), volumesWanted = true)
        names() shouldBe listOf("第02巻")
        writer.blank.toList() shouldBe listOf("第01巻")
        writer.shelf.written.keys shouldBe setOf(2)
    }
}
