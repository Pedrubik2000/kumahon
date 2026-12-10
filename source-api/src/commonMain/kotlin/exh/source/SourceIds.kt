package exh.source

// Lewd source IDs
const val LEWD_SOURCE_SERIES = 6900L

// KMK -->
const val EH_SOURCE_ID = 1713178126840476467 // LEWD_SOURCE_SERIES + 1
const val EXH_SOURCE_ID = 6225928719850211219 // LEWD_SOURCE_SERIES + 2
const val EH_PACKAGE = "eu.kanade.tachiyomi.extension.all.ehentai"
const val LOCAL_SOURCE_PACKAGE = "tachiyomi.source.local"
// KMK <--

const val PURURIN_SOURCE_ID = 2221515250486218861L

// If MERGED_SOURCE_ID is to update, remember to update updatesView.sq and libraryView.sq too
const val MERGED_SOURCE_ID = LEWD_SOURCE_SERIES + 69

// KMK -->
val EHENTAI_EXT_SOURCES = mapOf(
    8100626124886895451 to "ja", // E-Hentai (Ja)
    57122881048805941 to "en", // E-Hentai (En)
    4678440076103929247 to "zh", // E-Hentai (Zh)
    1876021963378735852 to "nl", // E-Hentai (Nl)
    3955189842350477641 to "fr", // E-Hentai (Fr)
    4348288691341764259 to "de", // E-Hentai (De)
    773611868725221145 to "hu", // E-Hentai (Hu)
    5759417018342755550 to "it", // E-Hentai (It)
    825187715438990384 to "ko", // E-Hentai (Ko)
    6116711405602166104 to "pl", // E-Hentai (Pl)
    7151438547982231541 to "pt-BR", // E-Hentai (PtBr)
    2171445159732592630 to "ru", // E-Hentai (Ru)
    3032959619549451093 to "es", // E-Hentai (Es)
    5980349886941016589 to "th", // E-Hentai (Th)
    6073266008352078708 to "vi", // E-Hentai (Vi)
    5499077866612745456 to "none", // E-Hentai (None)
    6140480779421365791 to "other", // E-Hentai (Other)
    EH_SOURCE_ID to "all", // E-Hentai (Multi)
)

val EXHENTAI_EXT_SOURCES = mapOf(
    4069364610143267166 to "ja", // E-Hentai (Ja)
    6024400692103629868 to "en", // E-Hentai (En)
    1394807835077780591 to "zh", // E-Hentai (Zh)
    3403092744483051659 to "nl", // E-Hentai (Nl)
    2063958147920418330 to "fr", // E-Hentai (Fr)
    4277540540471304114 to "de", // E-Hentai (De)
    5580677059017993793 to "hu", // E-Hentai (Hu)
    6348816521182710144 to "it", // E-Hentai (It)
    933801322201782118 to "ko", // E-Hentai (Ko)
    250678340923599076 to "pl", // E-Hentai (Pl)
    7151438547982231541 to "pt-BR", // E-Hentai (PtBr)
    2298110591802103872 to "ru", // E-Hentai (Ru)
    1471697890032830855 to "es", // E-Hentai (Es)
    5297549186919793998 to "th", // E-Hentai (Th)
    1904260310237764859 to "vi", // E-Hentai (Vi)
    2351087900641384311 to "none", // E-Hentai (None)
    609703168489499116 to "other", // E-Hentai (Other)
    EXH_SOURCE_ID to "all", // E-Hentai (Multi)
)

val eHentaiSourceIds = EHENTAI_EXT_SOURCES.keys + EXHENTAI_EXT_SOURCES.keys

// KMK <--
