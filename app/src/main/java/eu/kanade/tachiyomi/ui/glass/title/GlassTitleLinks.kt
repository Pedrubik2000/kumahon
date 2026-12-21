package eu.kanade.tachiyomi.ui.glass.title

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassPage
import eu.kanade.presentation.glass.GlassRail
import eu.kanade.presentation.glass.Pill
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.isTabletUi
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.ui.glass.discover.StaffWorks
import eu.kanade.tachiyomi.ui.glass.discover.SyncLru
import eu.kanade.tachiyomi.ui.glass.discover.TitleLinks
import eu.kanade.tachiyomi.ui.glass.discover.TitleLinksParse
import eu.kanade.tachiyomi.ui.glass.discover.TitleLinksText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

internal object TitleLinksStore {
    private const val FRESH_MS = 10 * 60_000L
    private val gate = Mutex()
    private val cache = SyncLru<Long, Pair<Long, TitleLinks>>(30)
    private val aniList get() = Injekt.get<TrackerManager>().aniList

    fun cached(mediaId: Long): TitleLinks? = cache.get(mediaId)?.second

    private fun keep(mediaId: Long, links: TitleLinks) = links.also { cache.put(mediaId, SystemClock.elapsedRealtime() to it) }

    suspend fun load(mediaId: Long): TitleLinks? {
        cache.get(mediaId)?.takeIf { SystemClock.elapsedRealtime() - it.first < FRESH_MS }?.let { return it.second }
        if (!aniList.isLoggedIn) return null
        return ask("links of $mediaId") { keep(mediaId, TitleLinksParse.page(null, aniList.core.titleLinks(mediaId, 1))) }
    }

    suspend fun moreStaff(mediaId: Long, old: TitleLinks): TitleLinks? =
        ask("staff of $mediaId") { keep(mediaId, TitleLinksParse.page(old, aniList.core.titleLinks(mediaId, old.staffPage + 1))) }

    suspend fun works(staffId: Long, old: StaffWorks, adultAllowed: Boolean): StaffWorks? {
        val type = old.nextType ?: return null
        return ask("works of $staffId") { TitleLinksParse.works(old, type, aniList.core.staffWorks(staffId, type, old.nextPage), adultAllowed) }
    }

    private suspend fun <T> ask(what: String, block: suspend () -> T): T? = try {
        gate.withLock { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logcat(LogPriority.WARN) { "AniList $what: ${e.message}" }
        null
    }
}

internal class TitleLinksModel(private val mediaId: Long) : ScreenModel {
    val links = MutableStateFlow(TitleLinksStore.cached(mediaId))
    private var asking = false

    init {
        screenModelScope.launch(Dispatchers.IO) { TitleLinksStore.load(mediaId)?.let { links.value = it } }
    }

    fun moreStaff() {
        val old = links.value?.takeIf { it.moreStaff } ?: return
        if (asking) return
        asking = true
        screenModelScope.launch(Dispatchers.IO) {
            TitleLinksStore.moreStaff(mediaId, old)?.let { links.value = it }
            asking = false
        }
    }
}

private class StaffWorksModel(private val staffId: Long, name: String, image: String?, private val adultAllowed: Boolean) : ScreenModel {
    val works = MutableStateFlow(StaffWorks(name = name, image = image))
    val failed = MutableStateFlow(false)
    private var asking = false

    init {
        more()
    }

    fun more() {
        val old = works.value.takeIf { it.nextType != null } ?: return
        if (asking) return
        asking = true
        screenModelScope.launch(Dispatchers.IO) {
            val next = TitleLinksStore.works(staffId, old, adultAllowed)
            if (next != null) works.value = next else failed.value = true
            asking = false
        }
    }
}

class GlassStaffScreen(
    private val staffId: Long,
    private val name: String,
    private val image: String?,
    private val adultAllowed: Boolean,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val model = rememberScreenModel { StaffWorksModel(staffId, name, image, adultAllowed) }
        val works by model.works.collectAsStateWithLifecycle()
        val failed by model.failed.collectAsStateWithLifecycle()
        val phone = !isTabletUi()
        val state = rememberLazyGridState()
        val count = works.manga.size + works.anime.size
        LaunchedEffect(state, count, works.nextType) {
            snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                .collect { if (it >= count - 6 && works.nextType != null && !failed) model.more() }
        }
        GlassPage {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(if (phone) 104.dp else 140.dp),
                state = state,
                modifier = Modifier.fillMaxSize().padding(start = if (phone) 16.dp else 108.dp, end = if (phone) 16.dp else 32.dp),
                contentPadding = PaddingValues(top = 24.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Pill(stringResource(MR.strings.glass_back), onClick = { navigator.pop() }, icon = "chevLeft", small = true)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            Box(Modifier.size(96.dp).clip(CircleShape).background(Glass.soft)) {
                                works.image?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(96.dp)) }
                            }
                            Text(works.name, fontSize = Glass.title, lineHeight = Glass.titleLine, fontWeight = FontWeight.Bold)
                        }
                        if (failed && count == 0) Text(stringResource(MR.strings.glass_staff_offline), color = Glass.secondary, fontSize = Glass.body)
                    }
                }
                listOf(MR.strings.glass_staff_manga to works.manga, MR.strings.glass_staff_anime to works.anime).forEach { (heading, list) ->
                    if (list.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                stringResource(heading, list.size).uppercase(),
                                color = Glass.secondary,
                                fontSize = Glass.caption,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.18.em,
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }
                        items(list, key = { "${heading.hashCode()}-${it.entry.mediaId}" }) { t ->
                            RelationTile(t, Modifier, TitleLinksText.line(t, relation = false)) { openLinked(context, navigator, t) }
                        }
                    }
                }
            }
            if (!phone) GlassRail(
                active = "none",
                onSelect = {
                    eu.kanade.tachiyomi.ui.glass.GlassHomeScreen.show(it)
                    navigator.popUntilRoot()
                },
                modifier = Modifier.padding(start = 20.dp, top = 24.dp),
            )
        }
    }
}
