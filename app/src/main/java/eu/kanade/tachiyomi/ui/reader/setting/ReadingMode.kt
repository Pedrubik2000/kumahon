package eu.kanade.tachiyomi.ui.reader.setting

import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.reader.viewer.Viewer
import eu.kanade.tachiyomi.ui.reader.viewer.pager.R2LPagerViewer
import tachiyomi.i18n.MR

enum class ReadingMode(
    val stringRes: StringResource,
    @DrawableRes val iconRes: Int,
    val flagValue: Int,
    val direction: Direction? = null,
    val type: ViewerType? = null,
) {
    DEFAULT(MR.strings.label_default, R.drawable.ic_reader_default_24dp, 0x00000000),
    RIGHT_TO_LEFT(
        MR.strings.right_to_left_viewer,
        R.drawable.ic_reader_rtl_24dp,
        0x00000002,
        Direction.Horizontal,
        ViewerType.Pager,
    ),
    ;

    companion object {
        const val MASK = 0x00000007

        // Trim 2: only paged right-to-left is left; any stored mode (0 = default aside) reads as R2L
        fun fromPreference(preference: Int?): ReadingMode = if (preference == DEFAULT.flagValue) DEFAULT else RIGHT_TO_LEFT

        @Suppress("UNUSED_PARAMETER")
        fun isPagerType(preference: Int): Boolean = true

        fun toViewer(
            preference: Int?,
            activity: ReaderActivity,
            // KMK -->
            @ColorInt seedColor: Int?,
            // KMK <--
        ): Viewer {
            return R2LPagerViewer(
                activity,
                // KMK -->
                seedColor = seedColor,
                // KMK <--
            )
        }
    }

    sealed interface Direction {
        data object Horizontal : Direction
        data object Vertical : Direction
    }

    sealed interface ViewerType {
        data object Pager : ViewerType
        data object Webtoon : ViewerType
    }
}
