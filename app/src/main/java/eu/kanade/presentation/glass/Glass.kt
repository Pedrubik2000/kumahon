package eu.kanade.presentation.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import eu.kanade.domain.ui.UiPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.R
import tachiyomi.i18n.MR

/** The five accent colours (DESIGN.md "Colours"); [dark] / [light] are the value for each mode. */
enum class GlassAccent(val key: String, val label: StringResource, val dark: Color, val light: Color) {
    ICE("ice", MR.strings.glass_accent_ice, Color(0xFF9CC9FF), Color(0xFF2A6AB5)),
    COPPER("copper", MR.strings.glass_accent_copper, Color(0xFFF0A47C), Color(0xFF9C4A1E)),
    JADE("jade", MR.strings.glass_accent_jade, Color(0xFF6FD3A0), Color(0xFF17704A)),
    VIOLET("violet", MR.strings.glass_accent_violet, Color(0xFFC2A8FF), Color(0xFF6B47C6)),
    NONE("none", MR.strings.glass_accent_none, Color(0xFFFFFFFF), Color(0xFF0D0D0D)),
}

val glassAccent = mutableStateOf(GlassAccent.ICE)

/** Reads the saved accent into [glassAccent]; App.onCreate calls it once (every activity shares the process). */
fun loadGlassAccent() {
    val key = Injekt.get<UiPreferences>().glassAccent().get()
    glassAccent.value = GlassAccent.entries.firstOrNull { it.key == key } ?: GlassAccent.ICE
}

/** Saves and applies the accent at once. */
fun setGlassAccent(accent: GlassAccent) {
    Injekt.get<UiPreferences>().glassAccent().set(accent.key)
    glassAccent.value = accent
}

/** Light or dark: "system" (follow the phone), "dark" or "light". */
val glassMode = mutableStateOf("system")

/** True while the Glass UI is dark. Every colour token reads it, so a change recolours everything live. Written by [ResolveGlassDark] (and once at start by [loadGlassMode]). */
val glassDark = mutableStateOf(true)

/** Reads the saved mode; App.onCreate calls it with the app context so the first frame already has the right mode. */
fun loadGlassMode(systemDark: Boolean) {
    val mode = Injekt.get<UiPreferences>().glassMode().get()
    glassMode.value = mode
    glassDark.value = mode == "dark" || (mode != "light" && systemDark)
}

/** Saves and applies the mode at once ([systemDark] is the phone's current setting, used for "system"). */
fun setGlassMode(mode: String, systemDark: Boolean) {
    Injekt.get<UiPreferences>().glassMode().set(mode)
    glassMode.value = mode
    glassDark.value = mode == "dark" || (mode != "light" && systemDark)
}

/** The phone's own dark setting. Not `isSystemInDarkTheme()`: AppCompat overrides the activity's value with the Classic theme choice. */
@Composable
fun phoneIsDark(): Boolean {
    LocalConfiguration.current // recompose when the configuration changes
    val ui = android.content.res.Resources.getSystem().configuration.uiMode // the system's resources: AppCompat never rewrites them
    return ui and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
}

/** Keeps [glassDark] in step with [glassMode] and the phone; called by the two Glass roots ([GlassPage], [GlassMaterialTheme]). */
@Composable
fun ResolveGlassDark() {
    val system = phoneIsDark()
    val dark = when (glassMode.value) {
        "dark" -> true
        "light" -> false
        else -> system
    }
    SideEffect { if (glassDark.value != dark) glassDark.value = dark }
}

private fun mode(dark: Color, light: Color) = if (glassDark.value) dark else light

/** The look in DESIGN.md (2026-11-30): square, neutral greys, no outlines, Inter. Every colour is a getter on [glassDark]: dark / light values from DESIGN.md. */
object Glass {
    val page: Color get() = mode(Color(0xFF080808), Color(0xFFF5F5F5))

    /** The accent drawn on a cover (its black track, a dark scrim): the dark-mode value in both modes. */
    val iceOnImage: Color get() = glassAccent.value.dark
    val panel: Color get() = mode(Color(0xFF151515), Color(0xFFFFFFFF))

    /** The popup and other things that float over a page. */
    val raised: Color get() = mode(Color(0xFF1E1E1E), Color(0xFFEBEBEB))

    /** The soft block behind secondary buttons and fields; [soft2] is the same on a raised surface. */
    val soft: Color get() = mode(Color(0xFF2A2A2A), Color(0xFFE0E0E0))
    val soft2: Color get() = mode(Color(0xFF3D3D3D), Color(0xFFC4C4C4))

    /** No outlines: every 1dp border and divider drawn with this is invisible. Fills that used it are [track]. */
    val line = Color.Transparent

    /** Progress tracks, a disabled button. */
    val track: Color get() = mode(Color.White.copy(alpha = 0.17f), Color(0xFFD6D6D6))

    /** The toggle when off. */
    val toggleOff: Color get() = mode(Color.White.copy(alpha = 0.20f), Color(0xFFC4C4C4))

    /** Text and icons on the page: white in dark, near-black in light. */
    val ink: Color get() = mode(Color.White, Color(0xFF0D0D0D))

    /** Text / icon ON an [ink] block (primary button, selected rail square, a selected cell). */
    val onInk: Color get() = mode(Color(0xFF080808), Color.White)

    /** Content drawn over a picture (hero title on a banner, a badge on a cover, the page number over a manga page): white in both modes. */
    val onImage = Color.White

    /** A dark scrim over a picture (white text on it): stays dark in both modes. */
    val imageScrim = Color(0xFF080808).copy(alpha = 0.85f)

    /** The accent the user picked (Settings > Look); the name stays from when it was always ice. Reads the snapshot state, so everything that draws with it recolours live. */
    val ice: Color get() = if (glassDark.value) glassAccent.value.dark else glassAccent.value.light

    /** The "off" side of a state shown only by [ice] against ink (a lit icon, the current volume): ink normally, quiet grey with No colour, where [ice] is ink too. */
    val stateOff: Color get() = if (glassAccent.value == GlassAccent.NONE) secondary else ink

    /** Text / icon on an [ice] fill: black on the light dark-mode accents, white on the dark light-mode ones. */
    val onAccent: Color get() = mode(Color.Black, Color.White)

    /** The "queued" blue of the volume status colours: fixed, does not follow the accent. */
    val queued = Color(0xFF9CC9FF)
    val secondary: Color get() = mode(Color(0xFFA6A6A6), Color(0xFF555555))
    val glass: Color get() = page.copy(alpha = 0.55f)
    val scrim: Color get() = page.copy(alpha = 0.85f)
    val bear = Color(0xFFC98A4B)

    /** Review: new / again / due counts and the due badge (canvas Review option C). Darker tones in light so the numbers read on the light page. */
    val blue: Color get() = mode(Color(0xFF6FA8FF), Color(0xFF1F5FBF))
    val red: Color get() = mode(Color(0xFFFF6B6B), Color(0xFFB3261E))
    val green: Color get() = mode(Color(0xFF7CC47F), Color(0xFF1B6E3C))

    /** Coverage box states. */
    val have: Color get() = ink.copy(alpha = 0.85f)
    val none: Color get() = ink.copy(alpha = 0.12f)

    val caption = 12.sp
    val body = 14.sp
    val label = 16.sp
    val heading = 22.sp
    val title = 32.sp
    val hero = 40.sp

    /** Radius 0 everywhere; the four names stay for the screens that still pass them. */
    val r8 = 0.dp
    val r10 = 0.dp
    val r12 = 0.dp
    val r16 = 0.dp

    val button = 48.dp
    val chip = 40.dp
    val rail = 56.dp

    /** Inter (SIL OFL 1.1, res/font/inter.ttf, a variable font); Japanese falls back to the system face. */
    @OptIn(ExperimentalTextApi::class)
    val font = FontFamily(
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map {
            Font(R.font.inter, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
        },
    )
}

/** A panel: its tone only, no line. [radius] is ignored (radius 0 everywhere). */
@Suppress("UNUSED_PARAMETER")
fun Modifier.glassPanel(radius: Dp = Glass.r16): Modifier = background(Glass.panel)

/** A card on the page: no fill, no line; its padding and spacing carry it. Things that float over content keep [glassPanel]. */
fun Modifier.glassCard(): Modifier = this

val GlassRailItems = listOf(
    Triple("home", "Home", "home"),
    Triple("library", "Library", "library"),
    Triple("discover", "Discover", "compass"),
    Triple("releases", "Releases", "calendar"),
    Triple("review", "Review", "cards"),
    Triple("stats", "Stats", "stats"),
    Triple("downloads", "Downloads", "download"),
    Triple("settings", "Settings", "gear"),
)

/** Cards due for review, shown as the green badge on the Review rail/bar item; the Review model keeps it current. Main thread only. */
val glassReviewDue = mutableIntStateOf(0)

/** Volumes out since Releases was last opened: the ice badge on the Releases rail/bar item (the shell and the page keep it current). Main thread only. */
val glassReleasesNew = mutableIntStateOf(0)

/** The text of the Review badge: null at 0. */
fun dueBadge(n: Int): String? = if (n <= 0) null else if (n > 99) "99+" else "$n"

/** The bear + five round buttons; [active] is one of the [GlassRailItems] ids (or "none"). */
/** Root of every glass screen: the page colour behind the system bars, white sans-serif text whatever the app theme's font is. */
@Composable
fun GlassPage(content: @Composable BoxScope.() -> Unit) {
    TrackGlassPage()
    GlassMaterialTheme {
        CompositionLocalProvider(
            LocalContentColor provides Glass.ink,
            LocalTextStyle provides TextStyle(fontFamily = Glass.font, fontFeatureSettings = "tnum", color = Glass.ink),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Glass.page)
                    .windowInsetsPadding(WindowInsets.systemBars),
                content = content,
            )
        }
    }
}

/** Glass pages on screen: MainActivity draws light status bar icons while any is (the previous look returns when the glass screen leaves, so classic screens keep their own). */
val glassPagesOnScreen = mutableIntStateOf(0)

@Composable
private fun TrackGlassPage() {
    DisposableEffect(Unit) {
        glassPagesOnScreen.intValue++
        onDispose { glassPagesOnScreen.intValue-- }
    }
}

/** The one Material3 scheme (dark or light) built from the Glass tokens: stock sheets, dialogs, menus, progress, dividers and switches inside the glass UI and the reader inherit it. */
private fun glassColorScheme(dark: Boolean, ice: Color): ColorScheme {
    val onIce = if (dark) Glass.page else Color.White
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = ice, // seek bar, switches, sliders, checkboxes, dialog buttons; the ink Pills use Glass colours directly
        onPrimary = onIce,
        primaryContainer = Glass.ink,
        onPrimaryContainer = Glass.onInk,
        secondary = ice,
        onSecondary = onIce,
        secondaryContainer = Glass.ink.copy(alpha = 0.12f),
        onSecondaryContainer = Glass.ink,
        tertiary = ice,
        onTertiary = onIce,
        background = Glass.page,
        onBackground = Glass.ink,
        surface = Glass.panel,
        onSurface = Glass.ink,
        surfaceVariant = Glass.panel,
        onSurfaceVariant = Glass.secondary,
        surfaceTint = Glass.panel,
        surfaceBright = Glass.panel,
        surfaceDim = Glass.page,
        surfaceContainerLowest = Glass.page,
        surfaceContainerLow = Glass.panel,
        surfaceContainer = Glass.panel,
        surfaceContainerHigh = Glass.panel,
        surfaceContainerHighest = Glass.panel,
        outline = Glass.track,
        outlineVariant = Glass.ink.copy(alpha = 0.08f),
        inverseSurface = Glass.ink,
        inverseOnSurface = Glass.onInk,
    )
}

/** The stock Material type scale in Inter (dialogs, menus, sheets inside the glass UI). */
private val GlassTypography = Typography().let { t ->
    fun TextStyle.inter() = copy(fontFamily = Glass.font)
    t.copy(
        displayLarge = t.displayLarge.inter(), displayMedium = t.displayMedium.inter(), displaySmall = t.displaySmall.inter(),
        headlineLarge = t.headlineLarge.inter(), headlineMedium = t.headlineMedium.inter(), headlineSmall = t.headlineSmall.inter(),
        titleLarge = t.titleLarge.inter(), titleMedium = t.titleMedium.inter(), titleSmall = t.titleSmall.inter(),
        bodyLarge = t.bodyLarge.inter(), bodyMedium = t.bodyMedium.inter(), bodySmall = t.bodySmall.inter(),
        labelLarge = t.labelLarge.inter(), labelMedium = t.labelMedium.inter(), labelSmall = t.labelSmall.inter(),
    )
}

@Composable
fun GlassMaterialTheme(content: @Composable () -> Unit) {
    ResolveGlassDark()
    MaterialTheme(
        colorScheme = remember(glassAccent.value, glassDark.value) { glassColorScheme(glassDark.value, Glass.ice) },
        shapes = RoundedCornerShape(0.dp).let { Shapes(it, it, it, it, it) },
        typography = GlassTypography,
        content = content,
    )
}

@Composable
fun GlassRail(
    active: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    onBearLongClick: () -> Unit = {},
    /** rail ids with an ice dot (an area that needs attention, canvas `Err-3`) */
    dots: Set<String> = emptySet(),
    /** Pinned under the buttons (the Needs attention button). With it the rail takes the height it is given and its buttons scroll when they don't fit. */
    bottom: (@Composable () -> Unit)? = null,
) = Column(modifier.width(Glass.rail), verticalArrangement = Arrangement.spacedBy(14.dp)) {
    Column(
        // a short window (a small tablet, split screen): the buttons scroll instead of running under the pinned one
        Modifier.weight(1f, fill = bottom != null).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .padding(bottom = 26.dp)
                .size(Glass.rail)
                .background(Glass.bear)
                .combinedClickable(onClick = {}, onLongClick = onBearLongClick)
                .semantics { contentDescription = "chimahon" },
            contentAlignment = Alignment.Center,
        ) {
            Text("熊", color = Color.Black, fontSize = Glass.heading, fontWeight = FontWeight.Bold)
        }
        GlassRailItems.forEach { (id, label, icon) ->
            val dot = id in dots
            val due = if (id == "review") glassReviewDue.intValue else 0
            val fresh = if (id == "releases") glassReleasesNew.intValue else 0
            GlassRailButton(
                icon = icon,
                label = listOfNotNull(label, "needs attention".takeIf { dot }, "$due due".takeIf { due > 0 }, "$fresh new".takeIf { fresh > 0 }).joinToString(", "),
                on = id == active,
                onClick = { onSelect(id) },
                dot = dot,
                badge = dueBadge(due + fresh),
                badgeColor = if (fresh > 0) Glass.ice else Glass.green,
            )
        }
    }
    bottom?.invoke()
}

/** One 56dp rail button: a plain icon, on a solid white square when [on]; [dot] = 14dp ice square top right; [badge] = ice count top right. */
@Composable
fun GlassRailButton(
    icon: String,
    label: String,
    on: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dot: Boolean = false,
    badge: String? = null,
    badgeColor: Color = Glass.ice,
) {
    // the dot and badge sit on the button's corner
    Box(modifier.size(Glass.rail)) {
        Box(
            Modifier
                .matchParentSize()
                .then(if (on) Modifier.background(Glass.ink) else Modifier)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            GlassIcon(icon, size = 24.dp, tint = if (on) Glass.onInk else Glass.ink, contentDescription = label)
        }
        // 2dp page-coloured ring around both, as on the canvas
        if (dot) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-1).dp, y = 1.dp)
                    .size(14.dp)
                    .background(Glass.page)
                    .padding(2.dp)
                    .background(Glass.ice),
            )
        }
        badge?.let {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-4).dp)
                    .heightIn(min = 24.dp)
                    .widthIn(min = 24.dp)
                    .background(Glass.page)
                    .padding(2.dp)
                    .background(badgeColor)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                // on the accent or the due green: black on the dark-mode tones, white on the light-mode ones
                Text(it, color = Glass.onAccent, fontSize = Glass.caption, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

/** White block = primary; otherwise the soft block with bold text ([onRaised] = inside the popup: one step lighter). [small] = the 40dp Back/secondary size; [centered] = content centred in the width it is given; a disabled one is the track fill with quiet text. */
@Composable
fun Pill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    icon: String? = null,
    small: Boolean = false,
    enabled: Boolean = true,
    trailingIcon: String? = null,
    centered: Boolean = false,
    /** unspecified = 14 for small and centered pills, 16 otherwise */
    fontSize: TextUnit = TextUnit.Unspecified,
    onRaised: Boolean = false,
) {
    val ink = when {
        !enabled -> Glass.secondary
        primary -> Glass.onInk
        else -> Glass.ink
    }
    Row(
        modifier
            .height(if (small) Glass.chip else Glass.button)
            .then(
                when {
                    !enabled -> Modifier.background(Glass.track)
                    primary -> Modifier.background(Glass.ink)
                    else -> Modifier.background(if (onRaised) Glass.soft2 else Glass.soft)
                },
            )
            .clickable(enabled = enabled, onClick = onClick)
            .then(
                if (centered) {
                    Modifier.padding(horizontal = 8.dp)
                } else {
                    Modifier.padding(
                        start = if (icon != null && small) 10.dp else if (small) 16.dp else 22.dp,
                        end = if (trailingIcon != null) 14.dp else if (small) 16.dp else 24.dp,
                    )
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (small) 4.dp else 8.dp, if (centered) Alignment.CenterHorizontally else Alignment.Start),
    ) {
        icon?.let { GlassIcon(it, size = if (small) 20.dp else 18.dp, tint = ink) }
        Text(
            text,
            color = ink,
            fontSize = fontSize.takeIf { it != TextUnit.Unspecified } ?: if (small || centered) Glass.body else Glass.label,
            fontWeight = if (enabled) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        trailingIcon?.let { GlassIcon(it, size = 20.dp, tint = ink) }
    }
}

/** The 48dp icon button: a bare icon, on a white square when [on]. [outlined] is kept for its callers and draws nothing (no outlines). A disabled one dims to 18%. */
@Composable
fun GlassRoundButton(
    icon: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    on: Boolean = false,
    outlined: Boolean = false,
    enabled: Boolean = true,
    tint: Color? = null,
    iconSize: Dp = 22.dp,
) {
    Box(
        modifier
            .size(Glass.button)
            .then(if (on) Modifier.background(Glass.ink) else Modifier)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        GlassIcon(
            icon,
            size = iconSize,
            tint = tint ?: if (on) Glass.onInk else if (enabled) Glass.ink else Glass.ink.copy(alpha = 0.18f),
            contentDescription = description,
        )
    }
}

/** A dark scrim pill on a cover corner (score, volume count); [content] is its text. */
@Composable
fun GlassBadge(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .padding(6.dp)
            .heightIn(min = 24.dp)
            .background(Glass.imageScrim) // on a cover: stays dark in both modes
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** A chip is bare text: selected = white, bold, one size up; the others quiet. [detail] is the ice number after the text (AniList tag rank). */
@Composable
fun GlassChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    /** a count after the text, in the accent (Library "Reading 56") */
    count: String? = null,
    /** trailing icon ("chevDown" for menus) */
    icon: String? = null,
    /** leading icon ("plus" on a tag chip) */
    leading: String? = null,
    strike: Boolean = false,
    /** an unselected chip that stands out (a half day, a tag that is filtered out): its text colour. Was its outline; nothing is outlined any more. */
    borderColor: Color = Glass.line,
) {
    val ink = if (selected) Glass.ink else if (borderColor != Glass.line) borderColor else Glass.secondary
    Row(
        modifier
            .height(Glass.chip)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        leading?.let { GlassIcon(it, size = 14.dp, tint = ink) }
        Text(
            text,
            color = ink,
            fontSize = if (selected) Glass.label else Glass.body,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            textDecoration = if (strike) TextDecoration.LineThrough else null,
            maxLines = 1,
        )
        detail?.let { Text(it, color = Glass.ice, fontSize = Glass.caption) }
        count?.let { Text(it, color = Glass.ice, fontSize = Glass.caption, maxLines = 1) }
        icon?.let { GlassIcon(it, size = 16.dp, tint = ink) }
    }
}

/** 4dp bar: white for known %, ice for reading progress. */
@Composable
fun Meter(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = Glass.ink,
    label: String? = null,
) {
    val bar: @Composable (Modifier) -> Unit = { m ->
        Box(m.height(4.dp).background(Glass.track)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(color))
        }
    }
    if (label == null) {
        bar(modifier)
    } else {
        Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            bar(Modifier.weight(1f))
            Text(label, color = Glass.secondary, fontSize = Glass.caption, maxLines = 1)
        }
    }
}

/** 2:3 cover (square, no shadow, no line), title under it; optional top-left badge, bottom progress bar, meter slot. */
@Composable
fun CoverCard(
    cover: Any?,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    progress: Float? = null,
    progressColor: Color = Glass.iceOnImage,
    meter: (@Composable () -> Unit)? = null,
) {
    Column(modifier.clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RectangleShape)
                .background(Glass.panel),
        ) {
            AsyncImage(
                model = cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            badge?.let {
                Text(
                    it,
                    color = Glass.onImage,
                    fontSize = Glass.caption,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .padding(4.dp)
                        .heightIn(min = 20.dp)
                        .widthIn(min = 20.dp)
                        .background(Glass.imageScrim)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            progress?.let {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color.Black.copy(alpha = 0.6f)), // on a cover
                ) {
                    Box(Modifier.fillMaxWidth(it.coerceIn(0f, 1f)).fillMaxHeight().background(progressColor))
                }
            }
        }
        Text(title, color = Glass.ink, fontSize = Glass.body, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        meter?.invoke()
    }
}

/** One 12dp box per volume, each its state colour ([Glass.have], [Glass.none], [Glass.queued]). */
@Composable
fun CoverageBar(cells: List<Color>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        cells.forEach { Box(Modifier.weight(1f).height(12.dp).background(it)) }
    }
}

/** 52x30 square switch: ice when on. */
@Composable
fun GlassToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(52.dp, 30.dp)
            .background(if (checked) Glass.ice else Glass.toggleOff)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
    ) {
        Box(
            Modifier
                .offset(x = if (checked) 26.dp else 4.dp, y = 4.dp)
                .size(22.dp)
                .background(if (checked) Glass.page else Glass.ink),
        )
    }
}

/** A [Pill] that fills the width it is given, content centred (the stacked and side-by-side action rows). */
@Composable
fun GlassWideButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    icon: String? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
) = Pill(text, onClick, modifier, primary = primary, icon = icon, centered = true, fontSize = fontSize)
