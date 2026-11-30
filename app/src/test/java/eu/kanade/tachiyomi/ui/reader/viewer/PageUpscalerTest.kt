package eu.kanade.tachiyomi.ui.reader.viewer

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PageUpscalerTest {

    @Test
    fun `only small pages are redrawn`() {
        assertTrue(PageUpscaler.shouldUpscale(650, 912))
        assertTrue(PageUpscaler.shouldUpscale(720, 1024))
        // a spread of two small pages
        assertTrue(PageUpscaler.shouldUpscale(1300, 912))
        // the usual blurry black-and-white scan
        assertTrue(PageUpscaler.shouldUpscale(1125, 1600))
        // already sharp
        assertFalse(PageUpscaler.shouldUpscale(1250, 1780))
        assertFalse(PageUpscaler.shouldUpscale(1350, 1920))
        // a long strip: narrow, but too many pixels at twice the size
        assertFalse(PageUpscaler.shouldUpscale(800, 12000))
        // a sliver has less picture than the model reads around a tile
        assertFalse(PageUpscaler.shouldUpscale(1100, 5))
        // bounds that could not be read
        assertFalse(PageUpscaler.shouldUpscale(-1, -1))
    }
}
