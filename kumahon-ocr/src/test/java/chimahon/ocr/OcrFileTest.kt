package chimahon.ocr

import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class OcrFileTest {

    private class MemoryStorage(var text: String? = null, var writable: Boolean = true) : OcrFileStorage {
        override fun read() = text
        override fun write(text: String): Boolean {
            if (writable) this.text = text
            return writable
        }
        override fun delete() {
            text = null
        }
    }

    private val json = Json { ignoreUnknownKeys = true }

    private fun page(text: String) =
        OcrPageData(listOf(OcrTextBlock(0.1f, 0.2f, 0.3f, 0.4f, listOf(text), vertical = true)), "ja")

    @Test
    fun `missing file loads as empty`() {
        OcrFile(MemoryStorage(), json).load() shouldBe OcrFile.EMPTY
    }

    @Test
    fun `blank file loads as empty`() {
        OcrFile(MemoryStorage("  \n"), json).load() shouldBe OcrFile.EMPTY
    }

    @Test
    fun `corrupt file loads as null and a save leaves it alone`() {
        val storage = MemoryStorage("not json {{{")
        val file = OcrFile(storage, json)
        file.load() shouldBe null
        file.savePage(0, page("a")) shouldBe null
        storage.text shouldBe "not json {{{"
    }

    @Test
    fun `pages round trip through a new OcrFile`() {
        val storage = MemoryStorage()
        OcrFile(storage, json).savePage(0, page("a"))
        OcrFile(storage, json).load()!!.pages shouldBe mapOf(0 to page("a"))
    }

    @Test
    fun `saving one page keeps the others and replaces the same page`() {
        val storage = MemoryStorage()
        val file = OcrFile(storage, json)
        file.savePage(0, page("a"))
        file.savePage(2, page("c"))
        file.savePage(0, page("a2"))
        file.load()!!.pages shouldBe mapOf(0 to page("a2"), 2 to page("c"))
    }

    @Test
    fun `known data is used as the base instead of reading`() {
        val storage = MemoryStorage()
        val known = OcrFileData(mapOf(5 to page("k")))
        OcrFile(storage, json).savePage(1, page("n"), known)!!.pages.keys shouldBe setOf(5, 1)
    }

    @Test
    fun `a failed write returns null`() {
        OcrFile(MemoryStorage(writable = false), json).savePage(0, page("a")) shouldBe null
    }

    @Test
    fun `delete removes the file`() {
        val storage = MemoryStorage()
        val file = OcrFile(storage, json)
        file.savePage(0, page("a"))
        file.delete()
        file.load() shouldBe OcrFile.EMPTY
    }

    @Test
    fun `existing file format is read unchanged`() {
        val text = """{"pages":{"3":{"blocks":[{"xmin":0.1,"ymin":0.2,"xmax":0.3,"ymax":0.4,"lines":["x"],""" +
            """"vertical":true}],"language":"ja","version":2}},"version":2}"""
        OcrFile(MemoryStorage(text), json).load()!!.pages[3]!!.blocks[0].lines shouldBe listOf("x")
    }
}
