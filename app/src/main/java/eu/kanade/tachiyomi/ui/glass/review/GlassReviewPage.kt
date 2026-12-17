package eu.kanade.tachiyomi.ui.glass.review

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassIcon
import eu.kanade.presentation.glass.GlassRailItems
import eu.kanade.presentation.glass.Meter
import eu.kanade.presentation.glass.Pill
import eu.kanade.presentation.reader.glass.GlassReaderTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import eu.kanade.presentation.glass.glassDark
import eu.kanade.tachiyomi.ui.glass.popup.PitchMorae

@Composable
internal fun DeleteCardConfirm(model: GlassReviewModel) {
    val word = model.card?.word?.let { ReviewLogic.parseWord(it).spelling } ?: return
    if (!model.confirmDelete) return
    GlassReaderTheme {
        AlertDialog(
            onDismissRequest = { model.confirmDelete = false },
            title = { Text("Delete this card?") },
            text = { Text("$word leaves Review on all your devices. Its review history stays.") },
            confirmButton = { TextButton(onClick = model::delete) { Text("Delete card") } },
            dismissButton = { TextButton(onClick = { model.confirmDelete = false }) { Text("Keep it") } },
        )
    }
}

@Composable
internal fun ReviewPageVisible(model: GlassReviewModel) {
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(model, owner) {
        val lc = owner.lifecycle
        val obs = androidx.lifecycle.LifecycleEventObserver { _, _ ->
            model.pageVisible(lc.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
        }
        lc.addObserver(obs)
        onDispose { lc.removeObserver(obs); model.pageVisible(false) }
    }
}

@Composable
fun GlassReviewPage(model: GlassReviewModel) {
    ReviewPageVisible(model)
    DeleteCardConfirm(model)
    LaunchedEffect(Unit) { model.start() }
    Box(Modifier.fillMaxSize()) {
        when {
            model.loading -> Unit
            model.card == null -> {
                ReviewTitle(Modifier.padding(start = 108.dp, top = 24.dp))
                if (model.canUndo) Pill("Undo", onClick = model::undo, modifier = Modifier.align(Alignment.TopEnd).padding(end = 24.dp, top = 24.dp), icon = "undo", small = true)
                ReviewEmpty(model, Modifier.align(Alignment.Center).widthIn(max = 520.dp).fillMaxWidth().height(300.dp))
            }
            else -> {
                Row(
                    Modifier.fillMaxWidth().padding(start = 108.dp, end = 24.dp, top = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text("${model.session.done} of ${model.session.total}", fontSize = Glass.body, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Meter(
                        fraction = if (model.session.total == 0) 0f else model.session.done.toFloat() / model.session.total,
                        modifier = Modifier.weight(1f),
                    )
                    ReviewCounts(model.session, Glass.body)
                    Pill("Sound: ${model.sound}", onClick = model::cycleSound, icon = "speaker", small = true)
                    if (model.canUndo) Pill("Undo", onClick = model::undo, icon = "undo", small = true)
                    Pill("Delete", onClick = { model.confirmDelete = true }, icon = "trash", small = true)
                }
                ReviewCard(model, Modifier.fillMaxSize().padding(start = 108.dp, end = 24.dp, top = 88.dp, bottom = 24.dp))
            }
        }
    }
}

private fun Modifier.speakingLine(on: Boolean, dotted: Boolean): Modifier =
    if (!on) this else drawBehind {
        val w = 3.dp.toPx()
        val y = size.height - w / 2
        drawLine(
            Glass.ice,
            androidx.compose.ui.geometry.Offset(0f, y),
            androidx.compose.ui.geometry.Offset(size.width, y),
            strokeWidth = w,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
            pathEffect = if (dotted) PathEffect.dashPathEffect(floatArrayOf(0.1f, w * 2.2f)) else null,
        )
    }

@Composable
private fun Modifier.tapText(onClick: () -> Unit): Modifier =
    clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)

@Composable
internal fun ReviewTitle(modifier: Modifier = Modifier) {
    Text(
        GlassRailItems.first { it.first == "review" }.second,
        modifier,
        fontSize = Glass.title,
        lineHeight = Glass.titleLine,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
internal fun ReviewCounts(session: ReviewLogic.Session, size: androidx.compose.ui.unit.TextUnit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("${session.newCount} new", color = Glass.blue, fontSize = size, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text("${session.againCount} again", color = Glass.red, fontSize = size, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text("${session.dueCount} due", color = Glass.green, fontSize = size, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

private val Hard: Color get() = if (glassDark.value) Color(0xFFB9B5C6) else Color(0xFF6B6678)

@Composable
internal fun ReviewCard(model: GlassReviewModel, modifier: Modifier) {
    val card = model.card ?: return
    BoxWithConstraints(modifier) {
        val wide = maxWidth >= 700.dp
        key(card.id) {
            val word = remember(card.word) { ReviewLogic.parseWord(card.word) }
            val faces = model.contexts.ifEmpty { listOf(ReviewFace("", ReviewLogic.cardSentence(card.sentence), null)) }
            val pager = rememberPagerState { faces.size }
            if (wide) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                    Box(Modifier.weight(1f).fillMaxHeight()) { ReviewFaces(model, faces, pager, word.spelling, wide) }
                    Column(Modifier.width(360.dp).fillMaxHeight().background(Glass.panel).padding(24.dp)) { ReviewPanel(model, card.meaning, word, wide) }
                }
            } else {
                val panel = remember { BringIntoViewRequester() }
                LaunchedEffect(model.shown) {
                    if (model.shown) {
                        withFrameNanos { }
                        panel.bringIntoView()
                    }
                }
                Column(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ReviewFaces(model, faces, pager, word.spelling, wide)
                        Column(Modifier.fillMaxWidth().bringIntoViewRequester(panel).background(Glass.panel).padding(16.dp)) { ReviewPanel(model, card.meaning, word, wide) }
                    }
                    Column(Modifier.padding(top = 8.dp)) { if (model.shown) ReviewRatings(model, 48.dp) else ReviewActions(model) }
                }
            }
        }
    }
}

@Composable
private fun ReviewFaces(model: GlassReviewModel, faces: List<ReviewFace>, pager: PagerState, spelling: String, wide: Boolean) {
    Column(if (wide) Modifier.verticalScroll(rememberScrollState()) else Modifier) {
        HorizontalPager(pager, Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) { i ->
            ReviewFaceView(model, faces[i], spelling, wide)
        }
        if (faces.size > 1) {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Swipe for the other contexts", color = Glass.secondary, fontSize = Glass.caption, modifier = Modifier.weight(1f))
                faces.indices.forEach { i ->
                    Box(Modifier.size(8.dp).background(if (i == pager.currentPage) Glass.ink else Glass.ink.copy(alpha = 0.3f)))
                }
            }
        }
    }
}

@Composable
private fun ReviewFaceView(model: GlassReviewModel, face: ReviewFace, spelling: String, wide: Boolean) {
    Column(Modifier.fillMaxWidth()) {
        face.image?.let { file ->
            AsyncImage(
                model = file,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                alignment = Alignment.TopStart,
                modifier = Modifier.fillMaxWidth().heightIn(max = if (wide) 400.dp else 260.dp).padding(bottom = 20.dp),
            )
        }
        if (face.where.isNotEmpty()) {
            Text(face.where, color = Glass.secondary, fontSize = Glass.body, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 8.dp))
        }
        val text = face.sentence.ifBlank { spelling }
        val mine = model.voiceText == text
        val making = mine && model.voice == GlassReviewModel.Voice.MakingSentence
        val speaking = mine && (making || model.voice == GlassReviewModel.Voice.Sentence)
        Text(
            marked(text, spelling),
            fontSize = if (wide) 30.sp else 22.sp,
            lineHeight = if (wide) 44.sp else 32.sp,
            modifier = Modifier.speakingLine(speaking, making).tapText { model.tapSentence(text) },
        )
    }
}

private fun marked(text: String, word: String): AnnotatedString = buildAnnotatedString {
    for ((part, hit) in ReviewLogic.segments(text, word)) {
        if (hit) withStyle(SpanStyle(color = Glass.ice, fontWeight = FontWeight.Bold)) { append(part) } else append(part)
    }
}

@Composable
private fun ColumnScope.ReviewPanel(model: GlassReviewModel, meaning: String, word: ReviewLogic.Word, wide: Boolean) {
    if (!model.shown) {
        Text("The word is hidden".uppercase(), color = Glass.secondary, fontSize = Glass.caption, fontWeight = FontWeight.SemiBold, letterSpacing = 0.12.em)
        if (wide) {
            Spacer(Modifier.weight(1f))
            ReviewActions(model)
        }
        return
    }
    Text(word.spelling, fontSize = if (wide) 48.sp else 40.sp, lineHeight = if (wide) 56.sp else 48.sp, fontWeight = FontWeight.Bold)
    val positions = model.pitch?.positions.orEmpty()
    val reading = word.reading
        .ifEmpty { word.spelling.takeIf { s -> s.all { it in 'ぁ'..'ヺ' || it == 'ー' } }.orEmpty() }
        .ifEmpty { model.pitch?.reading.orEmpty() }
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (reading.isNotEmpty() && (reading != word.spelling || positions.isNotEmpty())) {
                if (positions.isEmpty()) PitchMorae(reading, -1, false, 26.sp)
                positions.forEach { PitchMorae(reading, it, true, 26.sp) }
            }
        }
        val playing = model.voice == GlassReviewModel.Voice.Word
        val making = model.voice == GlassReviewModel.Voice.MakingWord
        Box(
            Modifier.size(44.dp).background(Glass.soft)
                .semantics { contentDescription = "Listen to the word" }
                .clickable(role = Role.Button, onClick = model::playWord),
            contentAlignment = Alignment.Center,
        ) {
            if (making) CircularProgressIndicator(Modifier.size(20.dp), color = Glass.ice, strokeWidth = 2.dp)
            else GlassIcon("speaker", size = 22.dp, tint = if (playing) Glass.ice else Glass.ink)
        }
    }
    if (model.wordNoRecording && model.sound != "off") {
        Text(
            if (model.phoneVoice) "No recording · tap for the phone voice" else "No recording",
            color = Glass.secondary, fontSize = Glass.caption, modifier = Modifier.padding(top = 6.dp),
        )
    }
    val senses = remember(meaning) { ReviewLogic.senses(meaning) }
    Column(
        (if (wide) Modifier.weight(1f).verticalScroll(rememberScrollState()) else Modifier).fillMaxWidth().padding(top = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        senses.forEach { Text(it, color = Glass.secondary, fontSize = 15.sp, lineHeight = 22.sp) }
    }
    if (wide) ReviewRatings(model, 52.dp)
}

@Composable
private fun ReviewRatings(model: GlassReviewModel, height: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf("Again" to Glass.red, "Hard" to Hard, "Good" to Glass.green, "Easy" to Glass.blue).forEachIndexed { i, (label, colour) ->
            Row(
                Modifier.fillMaxWidth().height(height).background(colour)
                    .clickable { model.answer(i + 1) }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, color = Glass.onInk, fontSize = Glass.label, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(model.intervals.getOrNull(i).orEmpty(), color = Glass.onInk.copy(alpha = 0.7f), fontSize = Glass.body, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ReviewActions(model: GlassReviewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PanelButton("Show", "eye", primary = true, onClick = model::show)
        PanelButton("Listen", "speaker", primary = false) { model.playSentence(model.currentSentence()) }
    }
}

@Composable
private fun PanelButton(label: String, icon: String, primary: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(52.dp).background(if (primary) Glass.ink else Glass.soft).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        val ink = if (primary) Glass.onInk else Glass.ink
        GlassIcon(icon, size = 22.dp, tint = ink)
        Text(label, color = ink, fontSize = Glass.label, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
internal fun ReviewEmpty(model: GlassReviewModel, modifier: Modifier = Modifier) {
    Column(
        modifier
            .drawBehind {
                drawRoundRect(
                    color = Glass.ink.copy(alpha = 0.3f),
                    cornerRadius = CornerRadius(16.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 12f))),
                )
            }
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (model.storeEmpty) {
            Text(
                "No cards yet. Mine a word while reading and it shows up here.",
                color = Glass.secondary,
                fontSize = Glass.label,
                textAlign = TextAlign.Center,
            )
        } else {
            Text("Nothing due", fontSize = Glass.heading, fontWeight = FontWeight.Bold)
            model.nextDue?.let {
                Text(
                    ReviewLogic.nextLabel(it, System.currentTimeMillis()),
                    color = Glass.secondary,
                    fontSize = Glass.label,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
internal fun ReviewSoundIcon(model: GlassReviewModel) {
    val on = model.sound == "auto"
    val off = model.sound == "off"
    Box(
        Modifier
            .size(Glass.chip)
            .clip(RectangleShape)
            .background(if (on) Glass.ink else Glass.panel)
            .border(1.dp, if (on) Glass.ink else Glass.line, RectangleShape)
            .semantics { contentDescription = "Sound: ${model.sound}" }
            .clickable(role = Role.Button, onClick = model::cycleSound),
        contentAlignment = Alignment.Center,
    ) {
        GlassIcon("speaker", size = 20.dp, tint = if (on) Glass.onInk else if (off) Glass.secondary else Glass.ink)
    }
}
