package chimahon.ocr

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class OcrPageFileTest {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    private val oldFile =
        """{"blocks":[{"xmin":0.1,"ymin":0.2,"xmax":0.3,"ymax":0.4,"lines":["a","b"],"vertical":false},""" +
            """{"xmin":0.5,"ymin":0.5,"xmax":0.6,"ymax":0.9,"lines":["c"],"vertical":true,""" +
            """"lineGeometries":[{"xmin":0.5,"ymin":0.5,"xmax":0.6,"ymax":0.9,"rotation":1.5}],"language":"ja"}],"language":"ja"}"""

    @Test
    fun oldFileLoadsAndWritesBackIdentical() {
        val page = json.decodeFromString<OcrPageData>(oldFile)
        page.blocks.size shouldBe 2
        page.blocks[1].vertical shouldBe true
        page.blocks[1].lineGeometries!![0].rotation shouldBe 1.5f
        json.encodeToString(page) shouldBe oldFile
    }

    @Test
    fun verticalIsAlwaysWritten() {
        val page = OcrPageData(listOf(OcrTextBlock(0f, 0f, 1f, 1f, listOf("x"))), "ja")
        json.encodeToString(page) shouldContain "\"vertical\":false"
    }
}
