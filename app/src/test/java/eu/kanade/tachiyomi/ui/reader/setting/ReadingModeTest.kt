package eu.kanade.tachiyomi.ui.reader.setting

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ReadingModeTest {

    @Test
    fun `a stored mode that no longer exists reads as right to left`() {
        // 1 = L2R, 3 = vertical, 4 = webtoon, 5 = continuous vertical, 99 = junk
        listOf(1, 2, 3, 4, 5, 99).forEach {
            ReadingMode.fromPreference(it) shouldBe ReadingMode.RIGHT_TO_LEFT
        }
    }

    @Test
    fun `zero stays the series default`() {
        ReadingMode.fromPreference(0) shouldBe ReadingMode.DEFAULT
    }
}
