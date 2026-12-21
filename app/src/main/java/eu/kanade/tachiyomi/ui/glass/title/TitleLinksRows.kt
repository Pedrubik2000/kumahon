package eu.kanade.tachiyomi.ui.glass.title

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.core.net.toUri
import cafe.adriel.voyager.navigator.Navigator
import coil3.compose.AsyncImage
import eu.kanade.presentation.glass.Glass
import eu.kanade.tachiyomi.ui.glass.discover.LinkKind
import eu.kanade.tachiyomi.ui.glass.discover.LinkedTitle
import eu.kanade.tachiyomi.ui.glass.discover.StaffPerson
import eu.kanade.tachiyomi.ui.glass.discover.TitleLinks
import eu.kanade.tachiyomi.ui.glass.discover.TitleLinksParse
import eu.kanade.tachiyomi.ui.glass.discover.TitleLinksText
import eu.kanade.tachiyomi.ui.glass.discover.openDiscoverTitle
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

@Composable
internal fun TitleLinksRows(
    links: TitleLinks,
    phone: Boolean,
    onTitle: (LinkedTitle) -> Unit,
    onStaff: (StaffPerson) -> Unit,
    onMoreStaff: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (links.isEmpty) return
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val cover = if (phone) (maxWidth - 16.dp) / 2.5f - 12.dp else 150.dp
        val portrait = if (phone) 96.dp else 124.dp
        Column(verticalArrangement = Arrangement.spacedBy(28.dp)) {
            if (links.relations.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Heading(stringResource(MR.strings.glass_title_relations))
                ShownRow(links.relations, more = false, onMore = {}, key = { it.entry.mediaId }, tileWidth = cover) { t ->
                    RelationTile(t, Modifier.width(cover), TitleLinksText.line(t)) { onTitle(t) }
                }
            }
            if (links.staff.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Heading(stringResource(MR.strings.glass_title_staff))
                ShownRow(links.staff, more = links.moreStaff, onMore = onMoreStaff, key = { it.id }, tileWidth = portrait + 24.dp) { p ->
                    StaffTile(p, portrait) { onStaff(p) }
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) =
    Text(text.uppercase(), color = Glass.secondary, fontSize = Glass.caption, fontWeight = FontWeight.SemiBold, letterSpacing = 0.18.em)

@Composable
private fun <T> ShownRow(
    all: List<T>,
    more: Boolean,
    onMore: () -> Unit,
    key: (T) -> Any,
    tileWidth: Dp,
    tile: @Composable (T) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val shown = if (open) all else all.take(TitleLinksParse.FIRST_SHOWN)
    val state = rememberLazyListState()
    if (open && more) {
        LaunchedEffect(state, all.size) {
            snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                .collect { if (it >= all.size - 4) onMore() }
        }
    }
    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(end = 16.dp)) {
        items(shown, key = key) { tile(it) }
        if (!open && (all.size > TitleLinksParse.FIRST_SHOWN || more)) item(key = "all") {
            Box(
                Modifier.width(tileWidth).clickable { open = true; if (more) onMore() }.padding(vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(MR.strings.glass_title_show_all, TitleLinksText.count(all.size, more)),
                    color = Glass.ink,
                    fontSize = Glass.body,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.background(Glass.soft).padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
internal fun RelationTile(t: LinkedTitle, modifier: Modifier, line: String, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AsyncImage(
            model = t.entry.coverLarge ?: t.entry.cover,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(0.7f).background(Glass.soft),
        )
        Text(
            t.entry.native ?: t.entry.romaji ?: t.entry.english.orEmpty(),
            fontSize = Glass.body,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(line, color = Glass.secondary, fontSize = Glass.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun StaffTile(p: StaffPerson, size: Dp, onClick: () -> Unit) {
    Column(
        Modifier.width(size + 24.dp).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(size).clip(CircleShape).background(Glass.soft)) {
            p.image?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size)) }
        }
        Text(p.name, fontSize = Glass.body, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Text(p.roles.joinToString(", "), color = Glass.secondary, fontSize = Glass.caption, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

private val KUMAPIE = listOf("io.github.pedrubik2000.kumapie.mobile" to false, "io.github.pedrubik2000.kumapie.mobile.debug" to true)

internal fun openLinked(context: Context, navigator: Navigator, t: LinkedTitle) {
    val id = t.entry.mediaId
    when (t.kind) {
        LinkKind.MANGA -> openDiscoverTitle(navigator, t.entry)
        LinkKind.NOVEL -> browse(context, TitleLinksParse.aniListUrl(t.kind, id))
        LinkKind.ANIME -> {
            val app = KUMAPIE.firstNotNullOfOrNull { (pkg, debug) ->
                Intent(Intent.ACTION_VIEW, TitleLinksParse.kumapieLink(id, debug).toUri())
                    .setPackage(pkg)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .takeIf { it.resolveActivity(context.packageManager) != null }
            }
            val opened = app != null && try {
                context.startActivity(app)
                true
            } catch (e: ActivityNotFoundException) {
                false
            }
            if (!opened) browse(context, TitleLinksParse.aniListUrl(t.kind, id))
        }
    }
}

private fun browse(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Unit
    }
}
