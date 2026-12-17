package kumahon.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kumahub.srs.Fsrs6
import kumahub.srs.LocalCards
import kumahub.srs.Srs
import eu.kanade.tachiyomi.ui.glass.review.ReviewLogic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class Face(val where: String, val sentence: String)

data class ReviewCard(val id: Long, val word: String, val sentence: String, val meaning: String)

class ReviewModel(private val api: KumapieCards, private val scope: CoroutineScope, private val device: () -> String? = { null }, private val sound: CardSound? = null) {
    var session by mutableStateOf(ReviewLogic.Session())
        private set
    var loading by mutableStateOf(true)
        private set
    var offline by mutableStateOf(false)
        private set
    var card by mutableStateOf<ReviewCard?>(null)
        private set
    var shown by mutableStateOf(false)
        private set
    var faces by mutableStateOf<List<Face>>(emptyList())
        private set
    var intervals by mutableStateOf<List<String>>(emptyList())
        private set
    var confirmDelete by mutableStateOf(false)
    var note by mutableStateOf<String?>(null)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var sentenceAudio by mutableStateOf<String?>(null)
        private set

    private val cards = HashMap<Long, JSONObject>()
    private val io = Mutex()
    private val fsrs = Fsrs6()
    private var busy = false
    private var pending: Pair<Long, Long>? = null

    suspend fun load() {
        io.withLock {
            val q = withContext(Dispatchers.IO) { runCatching { api.queue(System.currentTimeMillis()) } }
            loading = false
            val list = q.getOrNull()
            offline = list == null
            if (list.isNullOrEmpty() || !session.canReload) return
            list.forEach { cards[it.getLong("id")] = it }
            session = ReviewLogic.Session.start(list.map { it.getLong("id") }, list.filter { it.isNull("due") }.map { it.getLong("id") }.toSet())
            setCurrent()
        }
    }

    fun retry(): Job = scope.launch { load() }

    fun show() {
        if (card != null) shown = true
    }

    fun answer(rating: Int): Job = scope.launch {
        val c = card ?: return@launch
        if (!shown || busy) return@launch
        busy = true
        note = null
        try {
            val id = pending?.takeIf { it.first == c.id }?.second ?: Srs.newId().also { pending = c.id to it }
            val key = cards[c.id]?.optString("key") ?: return@launch
            val res = io.withLock {
                if (session.current != c.id) return@launch
                withContext(Dispatchers.IO) { runCatching { api.answer(key, c.word, rating, id, device()) } }
            }
            if (session.current != c.id) return@launch
            val code = (res.exceptionOrNull() as? KumapieCards.Refused)?.code
            if (code == 404) { offline = true; return@launch }
            val gone = code == 409
            if (res.isFailure && !gone) return@launch
            if (!gone && res.getOrNull() == null) { offline = true; return@launch }
            pending = null
            canUndo = !gone
            session = if (gone) session.copy(queue = session.queue.drop(1), prev = null) else session.answer(rating)
            if (setCurrent() == null) load()
        } finally { busy = false }
    }

    fun undo(): Job = scope.launch {
        val d = device() ?: return@launch
        if (!canUndo || busy) return@launch
        busy = true
        note = null
        try {
            val res = io.withLock { withContext(Dispatchers.IO) { runCatching { api.undo(d) } } }
            if (res.isFailure) { note = "Undo did not work."; return@launch }
            canUndo = false
            val o = res.getOrNull() ?: run { note = "Nothing to undo."; return@launch }
            val id = o.optLong("id").takeIf { o.has("id") } ?: return@launch
            cards[id] = o
            pending = null
            session = if (session.prev?.current == id) session.undo()
                else session.copy(queue = listOf(id) + session.queue.filter { it != id }, again = session.again - id, done = (session.done - 1).coerceAtLeast(0), prev = null)
            setCurrent()
        } finally { busy = false }
    }

    fun playSentence() {
        val name = sentenceAudio ?: return
        val s = sound ?: return
        scope.launch(Dispatchers.IO) { val b = api.media(name); note = if (b == null || !s.play(b, name)) "The sentence audio did not play." else null }
    }

    fun playWord() {
        val c = card ?: return
        val s = sound ?: return
        val w = ReviewLogic.parseWord(c.word)
        val reading = ReviewLogic.audioReading(cards[c.id]?.optString("fields", "{}") ?: "{}", w)
        scope.launch(Dispatchers.IO) { note = if (!s.playWord(w.spelling, reading)) "No recording of this word." else null }
    }

    fun delete(): Job = scope.launch {
        confirmDelete = false
        val c = card ?: return@launch
        if (busy) return@launch
        busy = true
        try {
            val key = cards[c.id]?.optString("key") ?: return@launch
            val ok = io.withLock { withContext(Dispatchers.IO) { runCatching { api.delete(key, c.word) }.getOrDefault(false) } }
            note = if (ok) "Card deleted." else "The card was not deleted."
            if (ok && session.current == c.id) {
                pending = null
                canUndo = false
                session = session.drop(c.id)
                if (setCurrent() == null) load()
            }
        } finally { busy = false }
    }

    private fun setCurrent(): Long? {
        val o = session.current?.let { cards[it] }
        val c = o?.let { ReviewCard(it.getLong("id"), it.optString("word"), it.optString("sentence"), it.optString("meaning")) }
        card = c
        shown = false
        faces = if (o == null || c == null) emptyList() else faces(o, c)
        intervals = o?.let(::labels).orEmpty()
        sentenceAudio = o?.let { CardSound.sentenceAudio(it.optString("fields", "{}")) }
        return c?.id
    }

    private fun faces(o: JSONObject, c: ReviewCard): List<Face> {
        val a = o.optJSONArray("contexts") ?: return emptyList()
        return List(a.length()) { LocalCards.Context.parse(a.getJSONObject(it)) }.map { x ->
            Face(ReviewLogic.whereLine(x.title, x.volume, x.page), x.sentence.ifBlank { ReviewLogic.cardSentence(c.sentence) })
        }
    }

    private fun labels(o: JSONObject): List<String> {
        if (listOf("stability", "difficulty", "lastReview").any(o::isNull)) return emptyList()
        val before = Fsrs6.State(o.getDouble("stability"), o.getDouble("difficulty"))
        val days = Srs.elapsedDays(o.getLong("lastReview"), System.currentTimeMillis())
        return (1..4).map { ReviewLogic.intervalLabel(fsrs.interval(fsrs.next(before, days, it).stability)) }
    }
}
