package eu.kanade.tachiyomi.ui.dictionary

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.materialkolor.PaletteStyle
import eu.kanade.presentation.theme.colorscheme.CustomColorScheme

// Generating the schemes from the seed took ~105 ms on the main thread when a popup opened; the result only depends on these three values.
private val dictionaryColorSchemes = java.util.concurrent.ConcurrentHashMap<Triple<Boolean, Boolean, Int>, ColorScheme>()

fun getDictionaryColorScheme(
    isDark: Boolean,
    isAmoled: Boolean,
    seedColor: Int,
): ColorScheme = dictionaryColorSchemes.getOrPut(Triple(isDark, isAmoled, seedColor)) {
    CustomColorScheme(seed = Color(seedColor), style = PaletteStyle.TonalSpot).getColorScheme(isDark, isAmoled, false)
}
