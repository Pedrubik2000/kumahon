package eu.kanade.presentation.reader.glass

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassChip
import eu.kanade.tachiyomi.ui.reader.viewer.ViewerNavigation
import eu.kanade.tachiyomi.ui.reader.viewer.navigation.DisabledNavigation
import eu.kanade.tachiyomi.ui.reader.viewer.navigation.EdgeNavigation
import eu.kanade.tachiyomi.ui.reader.viewer.navigation.KindlishNavigation
import eu.kanade.tachiyomi.ui.reader.viewer.navigation.LNavigation
import eu.kanade.tachiyomi.ui.reader.viewer.navigation.RightAndLeftNavigation
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import eu.kanade.domain.manga.model.readerOrientation
import eu.kanade.domain.manga.model.readingMode
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.glass.Pill
import eu.kanade.tachiyomi.ui.reader.setting.ReaderOrientation
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.setting.ReaderSettingsScreenModel
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import eu.kanade.tachiyomi.ui.reader.viewer.pager.R2LPagerViewer
import eu.kanade.tachiyomi.ui.reader.viewer.pager.VerticalPagerViewer
import eu.kanade.tachiyomi.ui.reader.viewer.webtoon.WebtoonViewer
import eu.kanade.tachiyomi.util.system.hasDisplayCutout
import tachiyomi.core.common.preference.getAndSet
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.api.get
import java.text.NumberFormat

// One composable per section of the Glass settings panel. Every preference of the classic tabs (ReadingModePage,
// GeneralSettingsPage, ColorFilterPage) is bound here directly; the classic pages stay for the classic dialog.

@Composable
private fun isWebtoon(screenModel: ReaderSettingsScreenModel): Boolean {
    val viewer by screenModel.viewerFlow.collectAsState()
    return viewer is WebtoonViewer
}

/** The Page tab: While reading, This series, then Fit and zoom (paged) or Long strip rows (only when reading a long strip). */
@Composable
internal fun GlassPageSection(screenModel: ReaderSettingsScreenModel) {
    val manga by screenModel.mangaFlow.collectAsState()
    val prefs = screenModel.preferences
    val webtoon = isWebtoon(screenModel)
    val readingMode = remember(manga) { ReadingMode.fromPreference(manga?.readingMode?.toInt()) }
    val orientation = remember(manga) { ReaderOrientation.fromPreference(manga?.readerOrientation?.toInt()) }
    val modes = listOf(
        ReadingMode.DEFAULT, ReadingMode.RIGHT_TO_LEFT, ReadingMode.LEFT_TO_RIGHT,
        ReadingMode.VERTICAL, ReadingMode.WEBTOON, ReadingMode.CONTINUOUS_VERTICAL,
    )
    GlassCap(stringResource(MR.strings.glass_rset_cap_reading), first = true)
    if (!webtoon) {
        GlassPrefInlineOptions(
            stringResource(SYMR.strings.page_layout),
            prefs.pageLayout(),
            listOf(MR.strings.glass_rset_single, MR.strings.glass_rset_double, MR.strings.glass_rset_auto).mapIndexed { i, r -> stringResource(r) to i },
        )
        GlassPrefToggle(stringResource(MR.strings.pref_crop_borders), prefs.cropBorders())
    }
    GlassPrefToggle(stringResource(MR.strings.pref_show_ocr_outlines), prefs.ocrOutlineVisible())
    GlassPrefToggle(stringResource(MR.strings.pref_ocr_outline_word_colour), prefs.ocrOutlineByWordColour(), stringResource(MR.strings.pref_ocr_outline_word_colour_hint))
    val byColour by prefs.ocrOutlineByWordColour().collectAsState()
    if (byColour) {
        val ow by prefs.ocrOutlineWordColourWidth().collectAsState()
        val oo by prefs.ocrOutlineWordColourOpacity().collectAsState()
        GlassSliderRow(stringResource(MR.strings.pref_ocr_outline_width), ow, 1..8, "$ow dp") { prefs.ocrOutlineWordColourWidth().set(it) }
        GlassSliderRow(stringResource(MR.strings.pref_ocr_outline_opacity), oo, 10..100, "$oo %") { prefs.ocrOutlineWordColourOpacity().set(it) }
    }
    // bigger OCR boxes = bigger text and bigger tap targets; both axes (Settings > Dictionary keeps X / Y apart)
    val dict = remember { uy.kohesive.injekt.Injekt.get<eu.kanade.tachiyomi.ui.dictionary.DictionaryPreferences>() }
    val boxScale by dict.ocrBoxScaleX().collectAsState()
    val boxPct = (boxScale * 100).toInt()
    GlassSliderRow(stringResource(MR.strings.pref_ocr_text_box_size), boxPct, 100..250, "$boxPct %") { v ->
        val s = (v / 10 * 10) / 100f
        dict.ocrBoxScaleX().set(s)
        dict.ocrBoxScaleY().set(s)
    }
    GlassCap(stringResource(MR.strings.glass_rset_scope))
    GlassValueRow(stringResource(MR.strings.pref_category_reading_mode), modes.map { stringResource(it.stringRes) to it }, readingMode) { screenModel.onChangeReadingMode(it) }
    GlassValueRow(stringResource(MR.strings.rotation_type), ReaderOrientation.entries.map { stringResource(it.stringRes) to it }, orientation) { screenModel.onChangeOrientation(it) }
    // in every mode: it decides whether a paged series switches to long strip (review 2026-12-02: strip-only hid it where it matters)
    GlassPrefToggle(stringResource(SYMR.strings.auto_webtoon_mode), prefs.useAutoWebtoon())
    if (webtoon) {
        GlassCap(stringResource(MR.strings.glass_rset_sub_strip))
        GlassStripRows(screenModel)
        return
    }
    GlassPrefValueRow(stringResource(SYMR.strings.pref_center_margin), prefs.centerMarginType(), ReaderPreferences.CenterMarginTypes.mapIndexed { i, r -> stringResource(r) to i })
    GlassPrefToggle(stringResource(SYMR.strings.invert_double_pages), prefs.invertDoublePages())
    val split by prefs.dualPageSplitPaged().collectAsState()
    GlassPrefToggle(stringResource(MR.strings.pref_dual_page_split), prefs.dualPageSplitPaged())
    if (split) GlassPrefToggle(stringResource(MR.strings.pref_dual_page_invert), prefs.dualPageInvertPaged())
    val rotate by prefs.dualPageRotateToFit().collectAsState()
    GlassPrefToggle(stringResource(MR.strings.pref_page_rotate), prefs.dualPageRotateToFit())
    if (rotate) GlassPrefToggle(stringResource(MR.strings.pref_page_rotate_invert), prefs.dualPageRotateToFitInvert())
    val scale by prefs.imageScaleType().collectAsState()
    GlassCap(stringResource(MR.strings.glass_rset_cap_fit))
    GlassPrefValueRow(stringResource(MR.strings.pref_image_scale_type), prefs.imageScaleType(), ReaderPreferences.ImageScaleType.mapIndexed { i, r -> stringResource(r) to i + 1 })
    GlassPrefValueRow(stringResource(MR.strings.pref_zoom_start), prefs.zoomStart(), ReaderPreferences.ZoomStart.mapIndexed { i, r -> stringResource(r) to i + 1 })
    if (scale in ReaderPreferences.zoomWideImagesAllowedList) {
        GlassPrefToggle(stringResource(MR.strings.pref_landscape_zoom), prefs.landscapeZoom())
    }
    GlassPrefToggle(stringResource(MR.strings.pref_navigate_pan), prefs.navigateToPan())
    Text(stringResource(MR.strings.glass_rset_strip_note), Modifier.padding(top = 6.dp), color = Glass.secondary, fontSize = Glass.caption)
}

/** Long strip rows (padding, scale, crop, split, rotate, auto webtoon): shown in the Page tab while reading a long strip. */
@Composable
internal fun GlassStripRows(screenModel: ReaderSettingsScreenModel) {
    val prefs = screenModel.preferences
    val manga by screenModel.mangaFlow.collectAsState()
    val readingMode = remember(manga) { ReadingMode.fromPreference(manga?.readingMode?.toInt()) }
    val scaleType by prefs.webtoonScaleType().collectAsState()
    if (readingMode != ReadingMode.CONTINUOUS_VERTICAL || prefs.longStripGapSmartScale().get()) {
        GlassValueRow(stringResource(KMR.strings.pref_webtoon_scale_type), ReaderPreferences.WebtoonScaleType.entries.map { stringResource(it.titleRes) to it }, scaleType) { prefs.webtoonScaleType().set(it) }
    }
    val padding by prefs.webtoonSidePadding().collectAsState()
    val percent = remember { NumberFormat.getPercentInstance() }
    GlassSliderRow(
        stringResource(MR.strings.pref_webtoon_side_padding), padding,
        ReaderPreferences.WEBTOON_PADDING_MIN..ReaderPreferences.WEBTOON_PADDING_MAX,
        percent.format(padding / 100f),
    ) { prefs.webtoonSidePadding().set(it) }
    GlassPrefToggle(stringResource(MR.strings.pref_crop_borders), prefs.cropBordersWebtoon())
    GlassPrefToggle(stringResource(MR.strings.pref_crop_borders) + " (" + stringResource(MR.strings.vertical_plus_viewer) + ")", prefs.cropBordersContinuousVertical())
    val split by prefs.dualPageSplitWebtoon().collectAsState()
    GlassPrefToggle(stringResource(MR.strings.pref_dual_page_split), prefs.dualPageSplitWebtoon())
    if (split) GlassPrefToggle(stringResource(MR.strings.pref_dual_page_invert), prefs.dualPageInvertWebtoon())
    val rotate by prefs.dualPageRotateToFitWebtoon().collectAsState()
    GlassPrefToggle(stringResource(MR.strings.pref_page_rotate), prefs.dualPageRotateToFitWebtoon())
    if (rotate) GlassPrefToggle(stringResource(MR.strings.pref_page_rotate_invert), prefs.dualPageRotateToFitInvertWebtoon())
}

/** The Sharper tab: the switch, the model, the size cap, the PC helper and the "sharpen this volume" job. */
@Composable
internal fun GlassSharperSection(screenModel: ReaderSettingsScreenModel, onCompare: (() -> Unit)? = null) {
    val prefs = screenModel.preferences
    val sharper by prefs.sharperPages().collectAsState()
    GlassCap(stringResource(MR.strings.glass_rset_cap_reading), first = true)
    GlassPrefToggle(stringResource(MR.strings.glass_reader_sharper_pages), prefs.sharperPages(), stringResource(MR.strings.glass_reader_sharper_pages_hint))
    if (sharper) {
        val volume by eu.kanade.tachiyomi.ui.reader.viewer.PageUpscaler.volumeProgress.collectAsState()
        val pcSilent by eu.kanade.tachiyomi.ui.reader.viewer.PageUpscaler.volumePcSilent.collectAsState()
        val context = androidx.compose.ui.platform.LocalContext.current
        GlassChip(
            stringResource(if (volume == null) MR.strings.glass_reader_sharper_volume else MR.strings.glass_reader_sharper_volume_stop),
            selected = volume != null,
            onClick = {
                if (volume == null) {
                    eu.kanade.tachiyomi.ui.reader.viewer.PageUpscaler.sharpenVolume(context)
                } else {
                    eu.kanade.tachiyomi.ui.reader.viewer.PageUpscaler.stopVolume()
                }
            },
        )
        Text(
            volume?.let { stringResource(MR.strings.glass_reader_sharper_volume_progress, it.first, it.second) }
                ?: if (pcSilent) stringResource(MR.strings.glass_reader_sharper_volume_pc_silent) else stringResource(MR.strings.glass_reader_sharper_volume_hint),
            color = Glass.secondary,
            fontSize = Glass.caption,
        )
        GlassCap(stringResource(MR.strings.glass_rset_cap_setup))
        // One choice of model (his wish: three switches were confusing). NomosUni exists only on a PC helper.
        val pc by prefs.sharperPagesPc().collectAsState()
        val picked by prefs.sharperPagesModel().collectAsState()
        val model = eu.kanade.tachiyomi.ui.reader.viewer.PageUpscaler.modelName(picked).let { if (it == "nomos" && pc.isBlank()) "best" else it }
        GlassValueRow(
            stringResource(MR.strings.glass_reader_sharper_model),
            buildList {
                add(stringResource(MR.strings.glass_reader_sharper_model_best) to "best")
                add(stringResource(MR.strings.glass_reader_sharper_model_fast) to "fast")
                if (pc.isNotBlank()) add("NomosUni" to "nomos")
            },
            model,
        ) { prefs.sharperPagesModel().set(it) }
        Text(
            stringResource(
                when (model) {
                    "fast" -> MR.strings.glass_reader_sharper_model_fast_hint
                    "nomos" -> MR.strings.glass_reader_sharper_model_nomos_hint
                    else -> MR.strings.glass_reader_sharper_model_best_hint
                },
            ),
            color = Glass.secondary,
            fontSize = Glass.caption,
        )
        onCompare?.let { GlassChip(stringResource(MR.strings.glass_compare_button), selected = false, onClick = it, leading = "eye") }
        if (model != "nomos") GlassPrefToggle(stringResource(MR.strings.glass_reader_sharper_pages_clean), prefs.sharperPagesDenoise())
        GlassPrefValueRow(stringResource(MR.strings.glass_reader_sharper_pages_max), prefs.sharperPagesMaxSide(), listOf(800, 1000, 1200).map { stringResource(MR.strings.glass_reader_sharper_pages_px, it) to it } + (stringResource(MR.strings.glass_reader_sharper_pages_no_limit) to Int.MAX_VALUE))
        eu.kanade.tachiyomi.ui.reader.viewer.PageUpscaler.readingSize()?.let {
            Text(stringResource(MR.strings.glass_reader_sharper_pages_this, it), color = Glass.secondary, fontSize = Glass.caption)
        }
        val pcToken by prefs.sharperPagesPcToken().collectAsState()
        eu.kanade.tachiyomi.ui.glass.stats.GlassField(
            value = pc,
            onChange = { prefs.sharperPagesPc().set(it) },
            label = stringResource(MR.strings.glass_reader_sharper_pc),
            hint = stringResource(MR.strings.glass_reader_sharper_pc_hint),
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
        )
        if (pc.isNotBlank()) {
            eu.kanade.tachiyomi.ui.glass.stats.GlassField(
                value = pcToken,
                onChange = { prefs.sharperPagesPcToken().set(it) },
                label = stringResource(MR.strings.glass_reader_sharper_pc_token),
            )
        }
    }
}

private val themes = listOf(
    MR.strings.black_background to 1,
    MR.strings.gray_background to 2,
    MR.strings.white_background to 0,
    MR.strings.automatic_background to 3,
)

/** The Light tab: While reading (brightness, background, keep screen on), then Colour filters. The bars stay: the page beside the panel changes live. */
@Composable
internal fun GlassLightSection(screenModel: ReaderSettingsScreenModel) {
    val prefs = screenModel.preferences
    GlassCap(stringResource(MR.strings.glass_rset_cap_reading), first = true)
    GlassPrefToggle(stringResource(MR.strings.pref_custom_brightness), prefs.customBrightness())
    val customBrightness by prefs.customBrightness().collectAsState()
    if (customBrightness) {
        val value by prefs.customBrightnessValue().collectAsState()
        GlassSliderRow(stringResource(MR.strings.pref_custom_brightness), value, -75..100, "$value") { prefs.customBrightnessValue().set(it) }
    }
    GlassPrefValueRow(stringResource(MR.strings.pref_reader_theme), prefs.readerTheme(), themes.map { (r, v) -> stringResource(r) to v })
    GlassPrefToggle(stringResource(MR.strings.pref_keep_screen_on), prefs.keepScreenOn())
    GlassCap(stringResource(MR.strings.glass_rset_cap_filters))
    GlassPrefToggle(stringResource(MR.strings.pref_custom_color_filter), prefs.colorFilter())
    val colorFilter by prefs.colorFilter().collectAsState()
    if (colorFilter) {
        val argb by prefs.colorFilterValue().collectAsState()
        listOf(
            MR.strings.color_filter_r_value to 16,
            MR.strings.color_filter_g_value to 8,
            MR.strings.color_filter_b_value to 0,
            MR.strings.color_filter_a_value to 24,
        ).forEach { (label, shift) ->
            val v = colorPart(argb, shift)
            GlassSliderRow(stringResource(label), v, 0..255, "$v") { new ->
                prefs.colorFilterValue().getAndSet { withColorPart(it, new, shift) }
            }
        }
        GlassPrefValueRow(stringResource(MR.strings.pref_color_filter_mode), prefs.colorFilterMode(), ReaderPreferences.ColorFilterMode.mapIndexed { i, p -> stringResource(p.first) to i })
    }
    GlassPrefToggle(stringResource(MR.strings.pref_grayscale), prefs.grayscale())
    GlassPrefToggle(stringResource(MR.strings.pref_inverted_colors), prefs.invertedColors())
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Pill(stringResource(MR.strings.glass_rset_reset_filters), onClick = {
            listOf(
                prefs.customBrightness(), prefs.colorFilter(), prefs.grayscale(), prefs.invertedColors(),
            ).forEach { it.delete() }
            prefs.customBrightnessValue().delete()
            prefs.colorFilterValue().delete()
            prefs.colorFilterMode().delete()
        }, small = true)
    }
}

/** Controls > Bars and screen: page number, fullscreen, cutout, and the seekbar options. */
@Composable
private fun GlassBarsRows(screenModel: ReaderSettingsScreenModel) {
    val prefs = screenModel.preferences
    GlassPrefToggle(stringResource(MR.strings.pref_show_page_number), prefs.showPageNumber())
    GlassPrefToggle(stringResource(MR.strings.pref_fullscreen), prefs.fullscreen())
    val fullscreen by prefs.fullscreen().collectAsState()
    if (LocalActivity.current?.hasDisplayCutout() == true && fullscreen) {
        GlassPrefToggle(stringResource(MR.strings.pref_cutout_short), prefs.drawUnderCutout())
    }
    GlassPrefToggle(stringResource(SYMR.strings.pref_force_horz_seekbar), prefs.forceHorizontalSeekbar())
    val horizontal by prefs.forceHorizontalSeekbar().collectAsState()
    if (!horizontal) {
        GlassPrefToggle(stringResource(SYMR.strings.pref_show_vert_seekbar_landscape), prefs.landscapeVerticalSeekbar())
        GlassPrefToggle(stringResource(SYMR.strings.pref_left_handed_vertical_seekbar), prefs.leftVerticalSeekbar())
    }
}

/** The page picture of one tap-zone layout: ice = next page, dark = previous, plain = the bars (inversion applied). */
@Composable
private fun TapZonePicture(nav: ViewerNavigation, rtl: Boolean, label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val shape = RectangleShape
    Column(modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(
            Modifier
                .fillMaxWidth(0.86f)
                .aspectRatio(0.72f)
                .graphicsLayer { alpha = if (selected) 1f else 0.45f }
                .clip(shape),
        ) {
            drawRect(Color(0xFFE9E7E2))
            nav.getRegions().forEach { r ->
                val color = when (r.type) {
                    // LEFT / RIGHT are screen sides: in a right-to-left pager LEFT is the next page
                    ViewerNavigation.NavigationRegion.NEXT -> Glass.ice
                    ViewerNavigation.NavigationRegion.PREV -> Color(0xFF3A3F47)
                    ViewerNavigation.NavigationRegion.LEFT -> if (rtl) Glass.ice else Color(0xFF3A3F47)
                    ViewerNavigation.NavigationRegion.RIGHT -> if (rtl) Color(0xFF3A3F47) else Glass.ice
                    else -> return@forEach
                }
                drawRect(color, Offset(r.rectF.left * size.width, r.rectF.top * size.height), Size(r.rectF.width() * size.width, r.rectF.height() * size.height))
            }
        }
        Text(label, color = if (selected) Glass.ink else Glass.secondary, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 2, textAlign = TextAlign.Center, lineHeight = 13.sp)
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(7.dp).clip(RectangleShape).background(color).border(1.dp, Glass.line, RectangleShape))
        Text(label, color = Glass.secondary, fontSize = Glass.caption)
    }
}

/** The Controls tab: Taps and zoom, Bars and screen, OCR. */
@Composable
internal fun GlassControlsSection(screenModel: ReaderSettingsScreenModel) {
    val prefs = screenModel.preferences
    val webtoon = isWebtoon(screenModel)
    val viewer by screenModel.viewerFlow.collectAsState()
    val rtl = viewer is R2LPagerViewer
    val vertical = viewer is VerticalPagerViewer
    val navPref = if (webtoon) prefs.navigationModeWebtoon() else prefs.navigationModePager()
    val invertPref = if (webtoon) prefs.webtoonNavInverted() else prefs.pagerNavInverted()
    val nav by navPref.collectAsState()
    val invert by invertPref.collectAsState()
    val smaller by prefs.smallerTapZone().collectAsState()
    val navs = remember(webtoon, vertical, invert, smaller) {
        listOf(
            // same default as PagerConfig / WebtoonConfig: L layout for webtoon and vertical paging
            if (webtoon || vertical) LNavigation() else RightAndLeftNavigation(),
            LNavigation(), KindlishNavigation(), EdgeNavigation(), RightAndLeftNavigation(), DisabledNavigation(),
        ).onEach { it.invertMode = invert }
    }
    GlassCap(stringResource(MR.strings.glass_rset_cap_taps), first = true)
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        navs.forEachIndexed { i, n ->
            TapZonePicture(n, rtl, stringResource(ReaderPreferences.TapZones[i]), nav == i, { navPref.set(i) }, Modifier.weight(1f))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LegendDot(Glass.ice, stringResource(MR.strings.glass_rset_legend_next))
        LegendDot(Color(0xFF3A3F47), stringResource(MR.strings.glass_rset_legend_prev))
        LegendDot(Color(0xFFE9E7E2), stringResource(MR.strings.glass_rset_legend_bars))
    }
    Box(Modifier.padding(top = 6.dp))
    if (nav != 5) {
        GlassValueRow(stringResource(MR.strings.pref_read_with_tapping_inverted), ReaderPreferences.TappingInvertMode.entries.map { stringResource(it.titleRes) to it }, invert) { invertPref.set(it) }
    }
    GlassPrefToggle(stringResource(KMR.strings.pref_viewer_nav_smaller_tap_zone), prefs.smallerTapZone())
    GlassPrefToggle(stringResource(MR.strings.pref_read_with_long_tap), prefs.readWithLongTap())
    if (webtoon) {
        GlassPrefToggle(stringResource(MR.strings.pref_double_tap_zoom), prefs.webtoonDoubleTapZoomEnabled())
        GlassPrefToggle(stringResource(KMR.strings.pref_pinch_to_zoom), prefs.webtoonPinchToZoomEnabled())
        GlassPrefToggle(stringResource(MR.strings.pref_webtoon_disable_zoom_out), prefs.webtoonDisableZoomOut())
    } else {
        GlassPrefToggle(stringResource(KMR.strings.pref_paged_disable_zoom_in), prefs.pagedDisableZoomIn())
        val noZoom by prefs.pagedDisableZoomIn().collectAsState()
        if (!noZoom) GlassPrefToggle(stringResource(MR.strings.pref_double_tap_zoom), prefs.pagedDoubleTapZoomEnabled())
    }
    GlassCap(stringResource(MR.strings.glass_rset_cap_bars))
    GlassBarsRows(screenModel)
    GlassCap(stringResource(MR.strings.glass_rset_sec_ocr))
    GlassPrefToggle(stringResource(MR.strings.pref_ocr_two_finger_gesture), prefs.ocrTwoFingerGestureEnabled())
}

private fun colorPart(color: Int, shift: Int) = (color shr shift) and 0xFF

private fun withColorPart(current: Int, value: Int, shift: Int) = (value shl shift) or (current and (0xFF shl shift).inv())

private val flashColors = listOf(
    MR.strings.pref_flash_style_black to ReaderPreferences.FlashColor.BLACK,
    MR.strings.pref_flash_style_white to ReaderPreferences.FlashColor.WHITE,
    MR.strings.pref_flash_style_white_black to ReaderPreferences.FlashColor.WHITE_BLACK,
)

/** The Turning tab: While reading (Auto-scroll button, page turn), then Set once (transitions, flash, smooth scroll). */
@Composable
internal fun GlassTurningSection(screenModel: ReaderSettingsScreenModel, extras: GlassSettingsExtras, onClose: () -> Unit) {
    val prefs = screenModel.preferences
    val webtoon = isWebtoon(screenModel)
    GlassCap(stringResource(MR.strings.glass_rset_cap_reading), first = true)
    extras.onAutoScroll?.let {
        Box(Modifier.padding(vertical = 4.dp)) {
            GlassChip(stringResource(MR.strings.glass_settings_auto_scroll), selected = false, onClick = { onClose(); it() }, leading = "play")
        }
    }
    GlassPrefInlineOptions(
        stringResource(MR.strings.glass_rset_page_turn),
        prefs.pageTurnStyle(),
        listOf(
            stringResource(MR.strings.glass_rset_turn_off) to "off",
            stringResource(MR.strings.glass_rset_turn_flip) to "flip",
            stringResource(MR.strings.glass_rset_turn_curl) to "curl",
        ),
    )
    GlassCap(stringResource(MR.strings.glass_rset_cap_setonce))
    GlassPrefToggle(stringResource(MR.strings.pref_page_transitions), if (webtoon) prefs.pageTransitionsWebtoon() else prefs.pageTransitionsPager())
    GlassPrefToggle(stringResource(MR.strings.pref_always_show_chapter_transition), prefs.alwaysShowChapterTransition())
    GlassPrefToggle(stringResource(MR.strings.pref_flash_page), prefs.flashOnPageChange())
    val flash by prefs.flashOnPageChange().collectAsState()
    if (flash) {
        val millis by prefs.flashDurationMillis().collectAsState()
        GlassSliderRow(
            stringResource(MR.strings.pref_flash_duration), millis / ReaderPreferences.MILLI_CONVERSION, 1..15,
            stringResource(MR.strings.pref_flash_duration_summary, millis),
        ) { prefs.flashDurationMillis().set(it * ReaderPreferences.MILLI_CONVERSION) }
        val interval by prefs.flashPageInterval().collectAsState()
        GlassSliderRow(
            stringResource(MR.strings.pref_flash_page_interval), interval, 1..10,
            pluralStringResource(MR.plurals.pref_pages, interval, interval),
        ) { prefs.flashPageInterval().set(it) }
        GlassPrefValueRow(stringResource(MR.strings.pref_flash_with), prefs.flashColor(), flashColors.map { (r, v) -> stringResource(r) to v })
    }
    if (webtoon) GlassPrefToggle(stringResource(SYMR.strings.pref_smooth_scroll), prefs.smoothAutoScroll())
}
