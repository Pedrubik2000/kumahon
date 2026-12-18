package kumahon.desktop

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import kotlin.math.roundToInt

enum class RemoveScope { HERE, EVERYWHERE, NEEDS_KUMAPIE }

class RemoveEverywhere(val can: () -> Boolean?, val remove: (String) -> Boolean)

const val OPEN_KUMAPIE = "Open kumapie to remove a dictionary."

class DictionariesModel(private val store: DictionaryStore, private val scope: CoroutineScope, private val switched: () -> Unit = {}, private val changed: () -> Unit = {}, private val pick: () -> List<File> = ::chooseZips) {
    var entries by mutableStateOf(emptyList<DictionaryStore.Entry>())
        private set
    var engine by mutableStateOf<String?>(DictionaryStore.STARTING)
        private set
    var moved by mutableStateOf(store.moved())
        private set
    var old by mutableStateOf<String?>(null)
        private set
    var importing by mutableStateOf<String?>(null)
        internal set
    var error by mutableStateOf<String?>(null)
    var filter by mutableStateOf<String?>(null)
    var confirm by mutableStateOf<String?>(null)
    var everywhere: RemoveEverywhere? = null
    var removeScope by mutableStateOf(RemoveScope.HERE)
        private set
    var picking by mutableStateOf(false)
        private set
    val busy get() = picking || importing != null

    var profiles by mutableStateOf(store.profiles())
        private set
    var active by mutableStateOf(store.activeId())
        private set

    fun refresh() {
        engine = store.engineMessage()
        entries = if (engine != null) emptyList() else try { store.entries() } catch (e: EngineDown) { engine = e.message; emptyList() }
        moved = store.moved()
        old = store.oldNotice()
        profiles = store.profiles()
        active = store.activeId()
    }

    suspend fun use(id: String) {
        if (busy) return
        guarded { store.setActive(id); switched() }
    }

    fun refreshLater() {
        scope.launch(Dispatchers.IO) { refresh() }
    }

    init {
        store.onSync = ::refreshLater
        refreshLater()
    }

    private suspend fun guarded(block: () -> Unit) {
        try {
            withContext(Dispatchers.IO) { block() }
        } catch (e: Exception) {
            error = e.message ?: "Something went wrong."
        }
        withContext(Dispatchers.IO) { refresh(); changed() }
    }

    fun add() {
        if (busy) return
        picking = true
        scope.launch(Dispatchers.IO) {
            try {
                importAll(pick())
            } finally {
                picking = false
            }
        }
    }

    suspend fun importAll(files: List<File>) {
        if (files.isEmpty()) return
        error = null
        val failed = mutableListOf<String>()
        for (f in files) {
            importing = f.name
            try {
                withContext(Dispatchers.IO) { store.import(f) }
            } catch (e: Exception) {
                failed += "Could not import ${f.name}: ${e.message ?: "the file cannot be read"}."
            }
            refresh()
        }
        importing = null
        withContext(Dispatchers.IO) { changed() }
        if (failed.isNotEmpty()) error = failed.joinToString("\n")
    }

    suspend fun askRemove(name: String) {
        removeScope = withContext(Dispatchers.IO) {
            val link = everywhere ?: return@withContext RemoveScope.HERE
            when (link.can()) {
                true -> RemoveScope.EVERYWHERE
                false -> RemoveScope.HERE
                null -> RemoveScope.NEEDS_KUMAPIE
            }
        }
        confirm = name
    }

    suspend fun remove(name: String) {
        val where = removeScope
        confirm = null
        if (busy || where == RemoveScope.NEEDS_KUMAPIE) return
        if (where == RemoveScope.EVERYWHERE && !withContext(Dispatchers.IO) { everywhere?.remove?.invoke(entries.firstOrNull { it.name == name }?.title ?: name) == true }) {
            error = OPEN_KUMAPIE
            return
        }
        guarded { if (where == RemoveScope.HERE || store.entries().any { it.name == name && !it.missing }) store.remove(name) }
    }

    suspend fun move(from: Int, to: Int) {
        val names = entries.map { it.name }.toMutableList()
        val last = entries.indexOfLast { !it.missing }
        val target = to.coerceIn(0, last)
        if (busy || from !in names.indices || entries[from].missing || from == target) return
        names.add(target, names.removeAt(from))
        guarded { store.setOrder(names) }
    }

    suspend fun toggle(name: String) {
        val e = entries.firstOrNull { it.name == name } ?: return
        if (busy) return
        guarded { store.setEnabled(name, !e.enabled) }
    }

    val shown get() = entries.filter { e -> filter == null || filter in e.types }
}

fun chooseZips(): List<File> {
    val d = FileDialog(null as Frame?, "Add dictionaries", FileDialog.LOAD)
    d.isMultipleMode = true
    d.file = "*.zip"
    d.setFilenameFilter { _, n -> n.endsWith(".zip", ignoreCase = true) }
    d.isVisible = true
    return d.files.toList()
}

private val ROW = 56.dp

@Composable
private fun Chip(label: String, on: Boolean, click: () -> Unit) =
    Box(Modifier.height(40.dp).clickable(onClick = click).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (on) Look.text else Look.quiet, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, fontSize = if (on) 16.sp else 14.sp)
    }

@Composable
private fun Button(label: String, primary: Boolean = false, enabled: Boolean = true, click: () -> Unit) =
    Box(
        Modifier.height(48.dp).alpha(if (enabled) 1f else 0.4f).background(if (primary) Look.text else Look.soft).clickable(enabled = enabled, onClick = click).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, fontWeight = FontWeight.Bold, color = if (primary) Look.page else Look.text) }

@Composable
private fun Switch(on: Boolean, enabled: Boolean, click: () -> Unit) =
    Box(Modifier.width(52.dp).height(30.dp).alpha(if (enabled) 1f else 0.4f).background(if (on) Look.accent else Color.White.copy(alpha = 0.20f)).clickable(enabled = enabled, onClick = click).padding(4.dp)) {
        Box(Modifier.size(22.dp).offset(if (on) 22.dp else 0.dp).background(if (on) Look.page else Look.text))
    }

@Composable
private fun Progress() {
    val t = rememberInfiniteTransition()
    val x by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart))
    Box(Modifier.fillMaxWidth().height(3.dp).background(Look.track)) {
        Box(Modifier.fillMaxWidth(0.3f).fillMaxHeight().graphicsLayer { translationX = size.width * 3.4f * x - size.width * 0.3f }.background(Look.accent))
    }
}

@Composable
fun DictionariesScreen(m: DictionariesModel) {
    val sc = rememberCoroutineScope()
    ProvideTextStyle(Look.base) {
        Column(Modifier.fillMaxSize().background(Look.page).verticalScroll(rememberScrollState()).padding(32.dp).widthIn(max = 880.dp)) {
            Text("DICTIONARIES", color = Look.quiet, fontSize = 12.sp, letterSpacing = 0.12.em, modifier = Modifier.padding(bottom = 18.dp))
            val busy = m.importing
            m.engine?.let { Text(it, color = Look.quiet, modifier = Modifier.padding(bottom = 14.dp)) }
            if (m.moved) Text("Dictionaries moved to a new engine: add them again.", color = Look.quiet, modifier = Modifier.padding(bottom = 14.dp))
            m.old?.let { Text(it, color = Look.quiet, modifier = Modifier.padding(bottom = 14.dp)) }
            if (m.engine == null && m.entries.isEmpty() && busy == null) {
                Text("No dictionaries yet.", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("Add a Yomitan dictionary (.zip) to look up words while you read.", color = Look.quiet, modifier = Modifier.padding(top = 8.dp, bottom = 18.dp))
                Button("Add dictionaries", primary = true, click = m::add)
            } else if (m.engine == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button("Add dictionaries", primary = true, enabled = !m.busy, click = m::add)
                    Box(Modifier.weight(1f))
                    for ((k, label) in listOf<Pair<String?, String>>(null to "All", "term" to "Term", "frequency" to "Frequency", "pitch" to "Pitch", "kanji" to "Kanji")) Chip(label, m.filter == k) { m.filter = k }
                }
                if (m.profiles.size > 1) Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("PROFILE", color = Look.quiet, fontSize = 12.sp, letterSpacing = 0.12.em, modifier = Modifier.padding(end = 8.dp))
                    for ((id, name) in m.profiles) Chip(name, m.active == id) { sc.launch { m.use(id) } }
                }
                if (busy != null) {
                    Text("Importing $busy…", color = Look.quiet, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
                    Progress()
                }
            }
            m.error?.let {
                Row(Modifier.fillMaxWidth().padding(top = 14.dp).background(Look.soft).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(it, modifier = Modifier.weight(1f))
                    Box(Modifier.height(40.dp).clickable { m.error = null }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { Text("Dismiss", color = Look.quiet, fontWeight = FontWeight.Bold) }
                }
            }
            m.confirm?.let { name ->
                Column(Modifier.fillMaxWidth().padding(top = 14.dp).background(Look.soft).padding(16.dp)) {
                    Text(
                        when (m.removeScope) {
                            RemoveScope.EVERYWHERE -> "Remove $name from all your devices?"
                            RemoveScope.NEEDS_KUMAPIE -> OPEN_KUMAPIE
                            RemoveScope.HERE -> "Remove $name?"
                        },
                        fontWeight = FontWeight.Bold, fontSize = 16.sp,
                    )
                    Text(
                        when (m.removeScope) {
                            RemoveScope.EVERYWHERE -> "This deletes its files from this PC, and from your tablet and phone at their next sync. You can add it again later."
                            RemoveScope.NEEDS_KUMAPIE -> "kumapie on this PC tells your other devices about the removal, and it is not running."
                            RemoveScope.HERE -> "This deletes its files from this PC. You can add it again later."
                        },
                        color = Look.quiet, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (m.removeScope != RemoveScope.NEEDS_KUMAPIE) Button("Remove", primary = true, enabled = !m.busy) { sc.launch { m.remove(name) } }
                        Button("Keep") { m.confirm = null }
                    }
                }
            }
            val list = m.shown
            Column(Modifier.padding(top = 14.dp)) {
                list.forEachIndexed { i, e ->
                    var drag by remember(e.name) { mutableStateOf(0f) }
                    Row(
                        Modifier.fillMaxWidth().height(ROW).zIndex(if (drag != 0f) 1f else 0f).graphicsLayer { translationY = drag }.background(if (drag != 0f) Look.soft else Color.Transparent),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(ROW).alpha(if (m.filter == null && !e.missing && !m.busy) 1f else 0.2f).pointerInput(m.filter, e.name, list.size, m.busy) {
                                if (m.filter != null || e.missing || m.busy) return@pointerInput
                                detectDragGestures(onDragEnd = {
                                    val to = (i + (drag / ROW.toPx()).roundToInt()).coerceIn(0, list.indexOfLast { !it.missing })
                                    drag = 0f
                                    sc.launch { m.move(i, to) }
                                }, onDragCancel = { drag = 0f }) { c, d -> c.consume(); drag += d.y }
                            },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Phosphor["grip"], null, Modifier.size(20.dp), tint = Look.quiet) }
                        Column(Modifier.weight(1f)) {
                            Text(e.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, color = if (e.missing) Look.quiet else Look.text)
                            Text(if (e.missing) "Files missing. Remove it and add it again." else e.types.joinToString(" · "), color = Look.quiet, fontSize = 13.sp)
                        }
                        if (!e.missing) Switch(e.enabled, enabled = !m.busy && !(e.enabled && m.entries.count { it.enabled && !it.missing } == 1)) { sc.launch { m.toggle(e.name) } }
                        Box(Modifier.size(ROW).alpha(if (m.busy) 0.4f else 1f).clickable(enabled = !m.busy) { sc.launch { m.askRemove(e.name) } }, contentAlignment = Alignment.Center) { Icon(Phosphor["trash"], null, Modifier.size(20.dp), tint = Look.quiet) }
                    }
                }
            }
        }
    }
}
