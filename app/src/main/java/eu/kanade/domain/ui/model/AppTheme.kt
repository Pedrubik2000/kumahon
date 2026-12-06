package eu.kanade.domain.ui.model

import dev.icerock.moko.resources.StringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR

// A stored name that is not here any more (the 2026-12 trim removed the other colour themes) reads back as the
// preference default: PreferenceStore.getEnum catches the unknown name.
enum class AppTheme(val titleRes: StringResource?) {
    DEFAULT(MR.strings.label_default),
    MONET(MR.strings.theme_monet),
    CUSTOM(KMR.strings.theme_custom),
}
