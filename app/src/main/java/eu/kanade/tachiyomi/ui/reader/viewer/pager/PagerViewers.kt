package eu.kanade.tachiyomi.ui.reader.viewer.pager

import androidx.annotation.ColorInt
import eu.kanade.tachiyomi.ui.reader.ReaderActivity

/**
 * Implementation of a right to left PagerViewer.
 */
class R2LPagerViewer(
    activity: ReaderActivity,
    // KMK -->
    @ColorInt seedColor: Int? = null,
    // KMK <--
) : PagerViewer(activity, seedColor) {
    /**
     * Creates a new right to left pager.
     */
    override fun createPager(): Pager {
        return Pager(activity)
    }

    /**
     * Moves to the next page. On a R2L pager the next page is the one at the left.
     */
    override fun moveToNext() {
        moveLeft()
    }

    /**
     * Moves to the previous page. On a R2L pager the previous page is the one at the right.
     */
    override fun moveToPrevious() {
        moveRight()
    }
}
