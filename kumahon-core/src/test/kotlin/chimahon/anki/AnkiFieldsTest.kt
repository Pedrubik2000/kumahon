package chimahon.anki

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class AnkiFieldsTest {
    @Test
    fun `field names come from the JSON list or the separator`() {
        AnkiFields.names("""[{"name":"Word"},{"name":"Sentence"}]""") shouldBe listOf("Word", "Sentence")
        AnkiFields.names("""["Word","Image"]""") shouldBe listOf("Word", "Image")
        AnkiFields.names("Word\u001fSentence\u001fImage") shouldBe listOf("Word", "Sentence", "Image")
        AnkiFields.names("[broken") shouldBe listOf("[broken")
    }

    @Test
    fun `checksum is the first 8 hex of sha1 like AnkiDroid`() {
        AnkiFields.checksum("") shouldBe 0xda39a3eeL
        AnkiFields.checksum("abc") shouldBe 0xa9993e36L
    }

    @Test
    fun `media base names keep only safe characters`() {
        AnkiFields.mediaBaseName("妖精さん v1 p58.jpg") shouldBe "v1_p58_jpg"
        AnkiFields.mediaBaseName("///") shouldBe "chimahon_media"
        AnkiFields.mediaBaseName("a".repeat(200)).length shouldBe 96
    }

    @Test
    fun `browser queries escape quotes and backslashes`() {
        AnkiFields.browserQuoted("""Japanese "Mined"\x""") shouldBe """Japanese \"Mined\"\\x"""
    }
}
