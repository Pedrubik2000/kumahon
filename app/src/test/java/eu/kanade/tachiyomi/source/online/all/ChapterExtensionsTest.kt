package eu.kanade.tachiyomi.source.online.all

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ChapterExtensionsTest {
    @Test
    fun `resolve relative and absolute entry points in order`() {
        extensionClasses("test.reader", "1.4", ".First; other.Second") shouldBe
            listOf("test.reader.First", "other.Second")
        extensionClasses("test.reader", "1.6", ".Factory") shouldBe listOf("test.reader.Factory")
    }

    @Test
    fun `reject unsupported APIs and malformed package or entry names`() {
        assertThrows<IllegalArgumentException> { extensionClasses("test.reader", "1.7", ".First") }
        assertThrows<IllegalArgumentException> { extensionClasses("../reader", "1.4", ".First") }
        assertThrows<IllegalArgumentException> { extensionClasses("test.reader", "1.4", ".First; ") }
    }
}
