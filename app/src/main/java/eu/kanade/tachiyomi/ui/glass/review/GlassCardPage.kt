package eu.kanade.tachiyomi.ui.glass.review

import android.graphics.BitmapFactory
import android.text.Html
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import chimahon.srs.Cards
import chimahon.srs.SyncTrigger
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kumahub.srs.Srs
import org.json.JSONObject
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

private class CardView(val card: Srs.Card, val word: String, val reading: String, val places: List<Place>, val reviews: Int, val lapses: Int, val picture: ImageBitmap?)

private class Place(val sentence: String, val where: String, val image: String?)

@Composable
fun GlassCardPage(noteId: Long, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var view by remember { mutableStateOf<CardView?>(null) }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(noteId) {
        view = withContext(Dispatchers.IO) {
            val k = runCatching { chimahon.srs.KumapieCards.of(context) }.getOrNull()
            val srs = if (k == null) Cards.store(context) else null
            val card = runCatching { if (k != null) k.byId(noteId)?.card else srs!!.cards(listOf(noteId)).firstOrNull() }.getOrNull() ?: return@withContext null
            val reading = runCatching { JSONObject(card.fields).optString("Reading") }.getOrDefault("")
            val places = srs?.contexts(card.id).orEmpty().map { Place(plain(it.sentence.orEmpty()), where(it.title, it.volume, it.page), it.image) }
                .ifEmpty { listOf(Place(plain(card.sentence), where(card.show, card.episode, null), k?.picture(card)?.path)) }
            val (reviews, lapses) = srs?.counts(listOf(card.id))?.get(card.id) ?: (0 to 0)
            val picture = places.first().image?.let { path ->
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(path, it) }
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = (bounds.outWidth / 480).coerceAtLeast(1) })?.asImageBitmap()
            }
            CardView(card, eu.kanade.tachiyomi.ui.reader.HachidoriAnki.plain(card.word), reading, places, reviews, lapses, picture)
        }
        if (view == null) onClose()
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Glass.page).systemBarsPadding()) {
            val v = view ?: return@Box
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 40.dp, vertical = 24.dp)) {
                Box(Modifier.size(Glass.button).clickable(onClick = onClose), contentAlignment = Alignment.CenterStart) {
                    GlassIcon("chevLeft", size = 24.dp, contentDescription = stringResource(MR.strings.action_close))
                }
                Spacer(Modifier.height(12.dp))
                if (v.reading.isNotBlank() && v.reading != v.word) Text(v.reading, color = Glass.secondary, fontSize = Glass.label, fontFamily = Glass.font)
                Text(v.word, color = Glass.ink, fontSize = 56.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text(plain(v.card.meaning), color = Glass.ink, fontSize = Glass.label, fontFamily = Glass.font)
                val first = v.places.first()
                Spacer(Modifier.height(32.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    v.picture?.let { Image(it, null, Modifier.width(160.dp), contentScale = ContentScale.FillWidth) }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Caption(stringResource(MR.strings.card_page_mined_from))
                        Text(marked(first.sentence, v.word), color = Glass.ink, fontSize = Glass.label)
                        if (first.where.isNotBlank()) Text(first.where, color = Glass.secondary, fontSize = Glass.body, fontFamily = Glass.font)
                    }
                }
                Spacer(Modifier.height(32.dp))
                Caption(stringResource(MR.strings.card_page_schedule))
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                    val card = v.card
                    if (card.stability == null) {
                        Stat(stringResource(MR.strings.card_page_new), stringResource(MR.strings.card_page_first_review_today))
                    } else {
                        val due = card.due ?: System.currentTimeMillis()
                        Stat(if (due <= System.currentTimeMillis()) stringResource(MR.strings.card_page_due_now) else relative(due), stringResource(MR.strings.card_page_next_review))
                        Stat("${v.reviews}", stringResource(MR.strings.card_page_reviews))
                        Stat("${v.lapses}", stringResource(MR.strings.card_page_lapses))
                        card.lastReview?.let { Stat(relative(it), stringResource(MR.strings.card_page_last_review)) }
                    }
                }
                val others = v.places.drop(1)
                if (others.isNotEmpty()) {
                    Spacer(Modifier.height(32.dp))
                    Caption(stringResource(MR.strings.card_page_also_met, others.size))
                    for (p in others) {
                        Spacer(Modifier.height(14.dp))
                        Text(marked(p.sentence, v.word), color = Glass.ink, fontSize = Glass.label)
                        if (p.where.isNotBlank()) Text(p.where, color = Glass.secondary, fontSize = Glass.body, fontFamily = Glass.font)
                    }
                }
                Spacer(Modifier.height(48.dp))
                if (!confirm) {
                    Row(
                        Modifier.background(Glass.raised).clickable { confirm = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(stringResource(MR.strings.card_page_delete), color = Glass.ink, fontSize = Glass.body, fontWeight = FontWeight.SemiBold, fontFamily = Glass.font)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(MR.strings.card_page_delete_confirm), color = Glass.ink, fontSize = Glass.body, fontFamily = Glass.font)
                        Text(
                            stringResource(MR.strings.card_page_keep),
                            Modifier.background(Glass.raised).clickable { confirm = false }.padding(horizontal = 16.dp, vertical = 12.dp),
                            color = Glass.ink, fontSize = Glass.body, fontFamily = Glass.font,
                        )
                        Text(
                            stringResource(MR.strings.card_page_delete),
                            Modifier.background(Glass.red).clickable {
                                scope.launch {
                                    withContext(Dispatchers.IO) { runCatching { delete(context, v.card.id) }.onFailure { android.util.Log.w("kumahon", "card delete failed: $it") } }
                                    onClose()
                                }
                            }.padding(horizontal = 16.dp, vertical = 12.dp),
                            color = Glass.onAccent, fontSize = Glass.body, fontWeight = FontWeight.SemiBold, fontFamily = Glass.font,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Caption(text: String) = Text(text.uppercase(), color = Glass.secondary, fontSize = Glass.caption, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, fontFamily = Glass.font)

@Composable
private fun Stat(value: String, label: String) = Column {
    Text(value, color = Glass.ink, fontSize = Glass.heading, fontWeight = FontWeight.SemiBold, fontFamily = Glass.font)
    Text(label, color = Glass.secondary, fontSize = Glass.body, fontFamily = Glass.font)
}

private fun delete(context: android.content.Context, id: Long) {
    chimahon.srs.KumapieCards.of(context)?.let { k -> runCatching { k.delete(id) }.onFailure { android.util.Log.w("kumahon", "card page delete failed: $it") }; return }
    val store = Cards.store(context)
    val c = store.card(id) ?: return
    if (Srs.DELETED in c.tags.split(' ')) return
    store.updateCard(c.id, c.word, c.sentence, c.meaning, c.fields, c.tags + " " + Srs.DELETED)
    SyncTrigger.request(context, "card page delete")
    chimahon.ocr.KumapieColours.clear()
}

private fun plain(html: String) = Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT).toString().trim()

private fun where(title: String?, volume: String?, page: Int?) = listOfNotNull(title, volume, page?.let { "p. $it" }).filter { it.isNotBlank() }.joinToString(" · ")

private fun relative(time: Long) = DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString()

@Composable
private fun marked(sentence: String, word: String): AnnotatedString = buildAnnotatedString {
    val at = if (word.isBlank()) -1 else sentence.indexOf(word)
    if (at < 0) return@buildAnnotatedString append(sentence)
    append(sentence.substring(0, at))
    withStyle(SpanStyle(color = Glass.ice, fontWeight = FontWeight.Bold)) { append(word) }
    append(sentence.substring(at + word.length))
}
