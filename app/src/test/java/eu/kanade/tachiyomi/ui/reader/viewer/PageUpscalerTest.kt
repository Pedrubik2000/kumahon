package eu.kanade.tachiyomi.ui.reader.viewer

import chimahon.reader.SharpenedPage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PageUpscalerTest {
    @Test
    fun `JaNai skips old copies and uncorrected responses while other models keep their cache`() {
        for (name in listOf("illustrationjanai", "mangajanai48")) {
            assertEquals("$name-aligned", SharpenedPage.cacheName(name))
            assertFalse(SharpenedPage.accepts(name, null))
            assertTrue(SharpenedPage.accepts(name, "1"))
        }
        for (name in listOf("cugan-clean", "waifu2x", "up2x-denoise3x")) {
            assertEquals(name, SharpenedPage.cacheName(name))
            assertTrue(SharpenedPage.accepts(name, null))
        }
    }

    @Test
    fun `only small pages are redrawn`() {
        assertTrue(PageUpscaler.shouldUpscale(650, 912))
        assertTrue(PageUpscaler.shouldUpscale(720, 1024))
        // a spread of two small pages
        assertTrue(PageUpscaler.shouldUpscale(1300, 912, 1200))
        // the usual black-and-white scan: too slow to redraw while reading, only when the setting is raised
        assertFalse(PageUpscaler.shouldUpscale(1125, 1600))
        assertTrue(PageUpscaler.shouldUpscale(1125, 1600, 1200))
        // already sharp
        assertFalse(PageUpscaler.shouldUpscale(1350, 1920, 1200))
        // "No limit": any width, up to 4.2 MP
        assertTrue(PageUpscaler.shouldUpscale(1350, 1920, Int.MAX_VALUE))
        assertFalse(PageUpscaler.shouldUpscale(2000, 2800, Int.MAX_VALUE))
        // a long strip: narrow, but too many pixels at twice the size
        assertFalse(PageUpscaler.shouldUpscale(800, 12000))
        // a sliver has less picture than the model reads around a tile
        assertFalse(PageUpscaler.shouldUpscale(800, 5))
        // bounds that could not be read
        assertFalse(PageUpscaler.shouldUpscale(-1, -1))
    }

    @Test
    fun `a saved page is upscaled past the reading limits`() {
        assertTrue(PageUpscaler.canExport(1350, 1920))
        assertTrue(PageUpscaler.canExport(2000, 2800))
        assertTrue(PageUpscaler.canExport(2800, 4000))
        assertFalse(PageUpscaler.canExport(4000, 5600))
        assertFalse(PageUpscaler.canExport(800, 5))
        assertFalse(PageUpscaler.canExport(-1, -1))
    }

    @Test
    fun `a big saved page gets more time than a page being read`() {
        assertEquals(45, PageUpscaler.exportSeconds(1125, 1600))
        assertEquals(90, PageUpscaler.exportSeconds(1403, 2048))
        assertEquals(270, PageUpscaler.exportSeconds(2800, 4000))
    }

    @Test
    fun `a page the PC did not answer for is not done`() {
        val step = PageUpscaler::volumeStep
        assertEquals(PageUpscaler.Step.DONE, step(false, false, true)) // nothing to redraw
        assertEquals(PageUpscaler.Step.DONE, step(true, true, false))
        assertEquals(PageUpscaler.Step.STOP, step(true, false, true)) // PC silent: stop the run
        assertEquals(PageUpscaler.Step.SKIPPED, step(true, false, false)) // failed another way: not counted, go on
    }
}
