package chimahon.srs

import kumahub.srs.PeerSync
import kumahub.srs.Srs
import kumahub.srs.WordKey
import kumahub.stats.ReadingSessions

import kumahub.srs.Fsrs6

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import kotlin.random.Random

/** kumahon's one flashcard store (two [Srs] on the same file break) and its sync with kumapie's device sync ([PeerSync]). */
object Cards {
    private var store: Srs? = null

    @Synchronized
    fun store(context: Context): Srs = store ?: Srs(AndroidSqlDb.open(context.applicationContext), Build.MODEL).also { it.timing = { m -> Log.i("KumahonTiming", m) }; store = it }

    private var received: ReceivedPlaces? = null

    @Synchronized
    fun received(context: Context): ReceivedPlaces = received ?: ReceivedPlaces(File(context.applicationContext.filesDir, "kumasync/hub_places.json"), { Log.w("kumahon", it) }).also { received = it }

    private var peer: PeerSync? = null

    /** The sync with kumapie (pairing, hub, status, [PeerSync.sync]) over this app's store and its kumahon_peer prefs. */
    @Synchronized
    fun peer(context: Context): PeerSync = peer ?: context.applicationContext.let { app ->
        // app = KUMAHON (the default); the trailing lambda is `log`
        PeerSync(AndroidPeerPrefs(app), { store(app) }, Build.MODEL.orEmpty(), log = { Log.i("kumahon", it) },
            body = { req ->
                runCatching { settingsOut?.invoke(req) }.onFailure { Log.w("kumahon", "settings out: $it") }
                sessionsOf(req.optString("device"))?.let { (device, own) -> ReadingSessions.addTo(req, device, own) }
            },
            answered = { receive(it, received(app), peer?.deviceName().orEmpty()) }).also {
            it.places = {
                val t0 = android.os.SystemClock.elapsedRealtime()
                placesOf(app).also { Log.i("KumahonTiming", "sync: places read ${android.os.SystemClock.elapsedRealtime() - t0} ms") }
            }
            it.partsCache = java.io.File(app.filesDir, "kumasync/hub_parts.json") // the hub then sends only changed parts
            it.label = android.provider.Settings.Global.getString(app.contentResolver, "device_name")?.ifBlank { null } ?: Build.MODEL // display only
        }
    }.also { peer = it }

    @Volatile var settingsOut: ((JSONObject) -> Unit)? = null
    @Volatile var settingsIn: ((JSONObject) -> Unit)? = null

    internal fun receive(answer: JSONObject, places: ReceivedPlaces, device: String) {
        places.take(answer, device)
        settingsIn?.invoke(answer)
        sessionsIn?.let { take ->
            runCatching { take(ReadingSessions.others(answer, device)) }.onFailure { e -> Log.w("kumahon", "sessions in: $e") }
        }
    }

    class SettingsPart(val out: () -> JSONObject, val into: (JSONObject) -> Unit)

    @Volatile var settingsPart: SettingsPart? = null

    private val syncLock = Any()

    fun quickSettings(context: Context): Boolean {
        val part = settingsPart ?: return false
        return kumahub.settings.QuickSettings.run(AndroidPeerPrefs(context.applicationContext), part.out, part.into, syncLock)
    }

    @Volatile var sessionsOut: ((String) -> List<ReadingSessions.Session>)? = null
    @Volatile var sessionsIn: ((List<ReadingSessions.Session>) -> Unit)? = null

    @Volatile private var lastSessions: Pair<String, List<ReadingSessions.Session>>? = null

    private fun sessionsOf(device: String): Pair<String, List<ReadingSessions.Session>>? {
        val out = sessionsOut ?: return null
        if (device.isBlank()) return null
        return runCatching { device to out(device) }
            .onSuccess { Log.i("kumahon", "sessions out: ${it.second.size}") }
            .onFailure { Log.w("kumahon", "sessions out: $it") }
            .getOrNull()?.also { lastSessions = it }
            ?: lastSessions?.takeIf { it.first == device }
    }

    /** The manga history rows for the hub's `read` places; set by the app (the database lives there). Blocking: called on the sync thread. */
    @Volatile var mangaRows: (() -> List<Places.ReadRow>)? = null

    // The last good places: the hub replaces this device's whole progress part, so a failed read must resend these, not nothing.
    @Volatile private var lastRead: Map<String, JSONObject> = emptyMap()

    /** (manga `read`, novel `books`) places for one sync; a side that fails resends its last good places; a book whose bookmark
     * could not be read this time (half-written) keeps its last place. ponytail: in memory only, an app restart forgets them. */
    private fun placesOf(context: Context): Pair<Map<String, JSONObject>, Map<String, JSONObject>> {
        val read = runCatching {
            val rows = mangaRows?.invoke().orEmpty()
            Places.read(rows).also { m ->
                Log.i("KumahonPlaces", "${rows.size} rows -> ${m.size} manga places")
                m.forEach { (k, v) -> Log.i("KumahonPlaces", "read $k -> $v") }
            }
        }.onFailure { Log.w("kumahon", "read places: $it") }.getOrNull()
            ?.also { lastRead = it } ?: lastRead
        return read to emptyMap()
    }

    /** One exchange of review events with kumapie ([PeerSync.sync]): false = not paired or it failed (never throws). Blocking: call it off the main thread. */
    fun sync(context: Context): Boolean = synchronized(syncLock) {
        val t0 = android.os.SystemClock.elapsedRealtime()
        (KumapieCards.of(context)?.let { k -> FollowHub.sync(peer(context), AndroidPeerPrefs(context.applicationContext), k::mainHub, k::sibling) } ?: peer(context).sync()).also {
            chimahon.ocr.KumapieColours.clear() // new known words, marks and reviews: page colours change
            Log.i("KumahonTiming", "sync with kumapie (ok=$it): ${android.os.SystemClock.elapsedRealtime() - t0} ms")
            if (it) chimahon.nearby.NearbyDevices.fromHub(context, 10 * 60_000L)
        }
    }

    /** The key kumapie matches this card by (`ja|spelling<TAB>reading`, from its `word` field and the `Reading` field), or null. */
    fun keyOf(card: Srs.Card): String? = PeerSync.keyOf(card)

    /**
     * The card of this store (not deleted) for a Japanese word and its reading: the lowest id whose key is the word's, as kumapie's
     * sync picks the card a review event goes to. Blocking (SQLite).
     */
    fun find(context: Context, word: String, reading: String): Srs.Card? {
        val want = WordKey.lookupKey(word, reading) ?: return null
        val t = System.nanoTime()
        // the key's spelling starts with a character the card's word field holds: SQL narrows to those cards, lowest id first
        val spelling = want.removePrefix("ja|").substringBefore('\t').ifEmpty { return null }
        // an ASCII first character (Tシャツ, CD) or '&' is too common to narrow by: use the first non-ASCII one; only an all-ASCII spelling scans every card
        val at = spelling.indexOfFirst { it.code >= 0x80 }
        val srs = store(context)
        val found = if (at >= 0) {
            val cp = spelling.codePointAt(at)
            // WordKey.plain() decodes entities (&#NNNN;, &amp;) before the key is built, so the raw column may hold the character as an entity:
            // search the character and its numeric entity
            srs.cardsWith(String(Character.toChars(cp)), "&#$cp;").firstOrNull { keyOf(it) == want }
        } else {
            srs.cards().sortedBy { it.id }.firstOrNull { keyOf(it) == want }
        }
        val ms = (System.nanoTime() - t) / 1_000_000
        if (ms >= 10) Log.i("KumahonTiming", "word card: ${if (found != null) "found" else "none"} in $ms ms") // dozens per page: only the slow ones
        return found
    }

    /**
     * The card the lookup popup shows and rates for a word: [find]'s, else the own card that colours it on the page by another key
     * (another spelling, the form tapped when it was mined), so the popup never calls a blue word new. [text] = the form on the page.
     */
    fun shownCard(context: Context, word: String, reading: String, text: String = ""): Srs.Card? =
        find(context, word, reading) ?: chimahon.ocr.KumapieLink.cardOf(context, word, text)

    /** A card of this store and the interval label of each answer (Again, Hard, Good, Easy) it would get now: the step [Srs.rate] takes, without writing. */
    class Preview(val card: Srs.Card, val labels: List<String>)

    /** [find]'s card with its four answer intervals from the real FSRS state; null when kumahon's own store has no card of the word. Blocking (SQLite). */
    fun preview(context: Context, word: String, reading: String, now: Long = System.currentTimeMillis(), text: String = ""): Preview? {
        KumapieCards.of(context)?.let { k ->
            val row = k.card(word, reading)?.takeIf { Srs.DELETED !in it.card.tags.split(' ') } ?: return null
            return if (row.hasState) labelled(context, row.card, now) else Preview(row.card, List(4) { "" })
        }
        val card = shownCard(context, word, reading, text) ?: return null // [text] as the popup's state asks: the same card or none
        return labelled(context, card, now)
    }

    private fun labelled(context: Context, card: Srs.Card, now: Long): Preview {
        val fsrs = store(context).fsrs
        val before = card.stability?.let { Fsrs6.State(it, card.difficulty!!) }
        val days = card.lastReview?.let { Srs.elapsedDays(it, now) } ?: 0
        return Preview(card, (1..4).map { eu.kanade.tachiyomi.ui.glass.review.ReviewLogic.intervalLabel(fsrs.interval(fsrs.next(before, days, it).stability)) })
    }

    /**
     * Another device has a card of exactly this word and reading (the hub's `carded` list: its key, or one of its other spellings with
     * the same reading). Not a homograph: 上手/うわて is not carded because 上手/じょうず is. Blocking (SQLite).
     */
    fun cardedElsewhere(context: Context, word: String, reading: String): Boolean {
        val want = WordKey.lookupKey(word, reading)?.removePrefix("ja|") ?: return false
        val read = want.substringAfter('\t', "")
        return store(context).carded().any { (k, forms) -> k == want || k == word || (word in forms && k.substringAfter('\t', "") == read) }
    }

    /** The four answer intervals a card made now would get: the labels for a word mined on another device, whose own card the first rating makes. */
    fun newLabels(context: Context): List<String> = store(context).fsrs.let { fsrs ->
        (1..4).map { eu.kanade.tachiyomi.ui.glass.review.ReviewLogic.intervalLabel(fsrs.interval(fsrs.next(null, 0, it).stability)) }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Runs [block] in the background (never delays the caller); an exception is logged, never thrown. */
    fun later(block: () -> Unit) {
        scope.launch {
            try { block() } catch (e: Exception) { Log.w("kumahon", "cards background step failed: $e") }
        }
    }

    /** Saves a screenshot as it is (no re-encoding) under `srs/contexts/` and answers its path. Blocking. */
    fun saveImage(context: Context, bytes: ByteArray): String {
        val dir = File(context.filesDir, "srs/contexts").apply { mkdirs() }
        // The bytes are what the reader encodes (WebP), so the extension says so.
        return File(dir, "${System.currentTimeMillis()}-${Random.nextInt(1000)}.webp").apply { writeBytes(bytes) }.path
    }

    /** A new context (where the word was met) on [card]; nothing when [sentence] is blank (R4: no sentence, no context). Blocking. */
    fun addContext(context: Context, card: Long, title: String?, volume: String?, page: Int?, sentence: String?, image: ByteArray? = null) {
        if (sentence.isNullOrBlank()) return
        store(context).addContext(card, title, volume, page, sentence, image?.let { saveImage(context, it) })
    }

    /**
     * A word met here: its card in this store (made unless [find] has it) and a context when there is a sentence.
     * One at a time, so two quick taps make one card. Blocking.
     */
    fun addMined(context: Context, word: String, reading: String, sentence: String, meaning: String, show: String?, episode: String?,
                 page: Int? = null, image: ByteArray? = null): Srs.Card = synchronized(store(context).mineLock) {
        val card = find(context, word, reading)
            ?: store(context).addCard(furigana(word, reading), sentence, meaning, show, episode, null,
                JSONObject().put("Reading", reading).toString(), "kumahon")
        addContext(context, card.id, show, episode, page, sentence, image)
        // the card is in the store: recolour the page now (red -> blue), not after the sync that follows (5 s + network)
        chimahon.ocr.KumapieColours.clear()
        card
    }

    /** The `word` field for a simple word, see [WordKey.furigana]. */
    fun furigana(word: String, reading: String): String = WordKey.furigana(word, reading)
}
