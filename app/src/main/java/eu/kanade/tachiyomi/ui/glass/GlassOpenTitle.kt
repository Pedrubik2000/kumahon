package eu.kanade.tachiyomi.ui.glass

import androidx.compose.runtime.Composable
import cafe.adriel.voyager.navigator.Navigator
import eu.kanade.tachiyomi.data.anilist.AniListLibrary
import eu.kanade.tachiyomi.ui.glass.title.GlassTitleScreen
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import android.content.Context
import tachiyomi.core.common.i18n.stringResource as contextString
import android.widget.Toast
import eu.kanade.tachiyomi.data.track.TrackerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.track.interactor.GetTracks

/** Every glass screen opens a title through here: the glass title page, local series or not. */
fun openTitle(navigator: Navigator, title: GlassTitle) {
    // a title off the list (Discover) stays findable by media id
    val library = Injekt.get<AniListLibrary>()
    if (library.entries.value.none { it.mediaId == title.mediaId }) library.remember(title.entry)
    navigator.push(GlassTitleScreen(title.mediaId))
}

/** A local manga id (history, stats, links, notifications) -> its glass title page via the manga's AniList track; a toast when it has none. */
suspend fun openMangaTitle(context: Context, navigator: Navigator, mangaId: Long) {
    val mediaId = withContext(Dispatchers.IO) { Injekt.get<GetTracks>().await(mangaId) }
        .firstOrNull { it.trackerId == TrackerManager.ANILIST }?.remoteId
        ?: Injekt.get<eu.kanade.domain.ui.UiPreferences>().chapterTitle(mangaId).get().lineSequence().first().toLongOrNull()
    if (mediaId != null) {
        // a title off his list has no entry yet: fetch it once so the page has its cover and AniList panel
        val library = Injekt.get<AniListLibrary>()
        if (library.get(mediaId) == null) {
            runCatching {
                val body = Injekt.get<TrackerManager>().aniList.core.mangaById(mediaId)
                eu.kanade.tachiyomi.ui.glass.discover.GlassDiscoverModel.parseBrowse(body).entries.firstOrNull()
            }.getOrNull()?.let(library::remember)
        }
        navigator.push(GlassTitleScreen(mediaId))
    } else Toast.makeText(context, context.contextString(MR.strings.glass_not_on_anilist), Toast.LENGTH_SHORT).show()
}

private val openScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

/** [openMangaTitle] for callers that are not suspending. */
fun openMangaTitleAsync(context: Context, navigator: Navigator, mangaId: Long) {
    openScope.launch { runCatching { openMangaTitle(context, navigator, mangaId) } } // ponytail: process scope; a DB error opens nothing instead of crashing
}

/** AniList list status → its label. */
@Composable
fun statusLabel(status: String): String = when (status) {
    "CURRENT" -> stringResource(MR.strings.glass_status_current)
    "PLANNING" -> stringResource(MR.strings.glass_status_planning)
    "COMPLETED" -> stringResource(MR.strings.glass_status_completed)
    "PAUSED" -> stringResource(MR.strings.glass_status_paused)
    "DROPPED" -> stringResource(MR.strings.glass_status_dropped)
    "REPEATING" -> stringResource(MR.strings.glass_status_repeating)
    else -> status
}
