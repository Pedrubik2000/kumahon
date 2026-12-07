package chimahon.ocr

import android.content.Context
import android.net.Uri
import android.util.Log
import android.util.LruCache
import chimahon.chardict.CharacterDictionary
import chimahon.lang.JapaneseModel
import chimahon.lang.WordColourer
import chimahon.srs.Cards
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Word colours, the same as kumapie's subtitles: red unknown, green due today, blue mined and never reviewed, known words keep the
 * normal text colour. One colour per character of the text. kumahon colours ON ITS OWN ([WordColourer]: its own split, its own cards,
 * the known list and marks kumapie's sync brought), on every device; kumapie's provider answers only faces, sense, marks and mining.
 */
object KumapieColours {
    // Darker than kumapie's subtitle colours: these draw on the OCR boxes' white background.
    val COLOURS = mapOf("u" to 0xFFD32F2F.toInt(), "d" to 0xFF2E7D32.toInt(), "b" to 0xFF1565C0.toInt())

    /** The outline colour of a box whose word colours are [colours]: red beats green beats blue; null = no coloured word. */
    /**
     * No coloured outline for furigana (only kana, 3 characters or fewer) or a tiny box (its short side under 2 % of the
     * page's short side): [shortSide] = the box's short side / the page's (his pick 2026-12-02; tune with his examples).
     */
    fun outlineSkipped(text: String, shortSide: Float): Boolean {
        val t = text.filterNot { it.isWhitespace() }
        return shortSide < 0.02f || (t.length <= 3 && t.all { it in '぀'..'ヿ' })
    }

    fun outlineColour(colours: IntArray?): Int? =
        colours?.let { c -> listOf("u", "d", "b").firstNotNullOfOrNull { k -> COLOURS.getValue(k).takeIf { it in c } } }
    /** The colours are read again after a minute (cards fall due), as kumapie's provider did. */
    private const val MAX_AGE_MS = 60_000L

    // Word colouring: the switch (default on: existing users keep their colours), the optional dojo server Jiten's two files come from
    // (<server>/api/models/<file>; empty = Sudachi alone), the dictionary and the colourer over kumahon's own store.
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("kumahon_colours", Context.MODE_PRIVATE)
    fun enabled(context: Context): Boolean = prefs(context).getBoolean("wordColouring", true)
    fun setEnabled(context: Context, on: Boolean) { prefs(context).edit().putBoolean("wordColouring", on).apply(); clear() }
    fun server(context: Context): String = prefs(context).getString("colouringServer", "").orEmpty()
    fun setServer(context: Context, url: String) { prefs(context).edit().putString("colouringServer", url.trim()).apply() }

    private var japanese: JapaneseModel? = null
    private var colourer: WordColourer? = null

    @Synchronized
    internal fun colourer(context: Context): WordColourer {
        val app = context.applicationContext
        val model = japanese ?: JapaneseModel(java.io.File(app.filesDir, "sudachi"), server = { server(app) }).also { japanese = it }
        return colourer ?: WordColourer({ Cards.store(app) }, model::words, model::autoKnown, model::spellings).also { colourer = it }
    }

    private val downloading = java.util.concurrent.atomic.AtomicBoolean()
    /** Own thread: a download of minutes must never hold the worker that colours pages, asks faces and AniList. */
    private val downloader = Executors.newSingleThreadExecutor { r -> Thread(r, "kumahon-dictionary").apply { isDaemon = true } }
    /** No new attempt before this time (ms): after a failure, and after Jiten's files were thrown away. */
    @Volatile private var retryAt = 0L
    private const val RETRY_MS = 10 * 60_000L

    /** Pages (views) and lists to redraw / reload when the dictionary arrives or the colours change; each removes itself when it goes. */
    private val redraws = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()
    private val dictionaryReady = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()
    /** [listener] runs when colours may have changed (a sync, a rating, a mark, the dictionary): a page view invalidates itself. Returns the remover. */
    fun onRedraw(listener: () -> Unit): () -> Unit { redraws += listener; return { redraws -= listener } }
    /** [listener] runs once the dictionary has been downloaded (the page words list loads again). Returns the remover. */
    fun onDictionary(listener: () -> Unit): () -> Unit { dictionaryReady += listener; return { dictionaryReady -= listener } }

    private fun metered(context: Context): Boolean =
        (context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager)?.isActiveNetworkMetered != false

    /**
     * The dictionary (Sudachi, then Jiten's files when a server is set) is fetched on its own thread, one download at a time,
     * never twice within [RETRY_MS] of a failure. The 80 MB Sudachi dictionary waits for an unmetered network (Wi-Fi).
     */
    private fun download(context: Context) {
        val model = japanese ?: return
        if (System.currentTimeMillis() < retryAt || System.currentTimeMillis() - model.droppedAt < RETRY_MS) return
        if (metered(context)) return // Sudachi's 80 MB, Jiten's 45 MB and the daily look at the release: Wi-Fi only
        if (!downloading.compareAndSet(false, true)) return
        downloader.execute {
            try {
                val had = model.isReady
                model.download()
                Log.i("KumapieColours", "dictionary download done: ${model.splitterState}")
                model.failure?.let { Log.w("KumapieColours", "Japanese dictionary: $it"); retryAt = System.currentTimeMillis() + RETRY_MS }
                if (model.isReady && !had) {
                    clear()
                    dictionaryReady.forEach { it() }
                }
            } finally { downloading.set(false) }
        }
    }

    /** kumapie's answer for one text: its rows (start, length, status) and the colours drawn from them. */
    private class Entry(val rows: List<Triple<Int, Int, String>>?, val colours: IntArray?, val time: Long)
    private val cache = LruCache<String, Entry>(500)
    private val asking = ConcurrentHashMap.newKeySet<String>()
    private val worker = Executors.newSingleThreadExecutor()

    /** The text's colours (0 = normal) when known, else null; asks kumapie in the background and calls [ready] once it answered. */
    fun of(context: Context, text: String, ready: () -> Unit): IntArray? {
        if (!enabled(context)) return null
        val hit = cache.get(text)
        if (hit == null || System.currentTimeMillis() - hit.time > MAX_AGE_MS) {
            if (asking.add(text)) {
                worker.execute {
                    val colours = ask(context.applicationContext, text)?.colours
                    asking.remove(text)
                    if (colours != null) ready()
                }
            }
        }
        return hit?.colours
    }

    /** A character's name in a text: where it starts and the character's picture, cut to a circle. */
    class Face(val start: Int, val picture: android.graphics.Bitmap)
    private val faceCache = LruCache<String, List<Face>>(500)
    private val pictures = ConcurrentHashMap<String, android.graphics.Bitmap>()

    /**
     * The characters' names in [text] with a picture, as kumapie's subtitles show them: from kumahon's OWN character dictionary
     * ([CharacterDictionary]) once one is built, from kumapie's provider (`faces`) only while none is. Not gated by the colouring
     * switch, only by its own ("Show character faces"). Null until answered ([ready] is called then, when there are any).
     */
    fun faces(context: Context, text: String, ready: () -> Unit): List<Face>? {
        if (!CharacterDictionary.facesEnabled(context)) return null
        val work = work
        val stamp = CharacterDictionary.builtAt(context) // 0: none built, kumapie answers
        val key = "$stamp\n${work.orEmpty()}\n$text"
        faceCache.get(key)?.let { return it }
        if (System.currentTimeMillis() >= notReadyUntil && asking.add("faces:$key")) {
            val app = context.applicationContext // not the Activity: the queued task must not hold it
            worker.execute {
                val faces = runCatching { if (stamp > 0) ownFaces(app, text, work, stamp) else askFaces(app, text, work) }
                    .onFailure { Log.w("KumapieColours", "faces: $it") }.let { if (it.isFailure && faceFailures.merge(key, 1, Int::plus)!! >= MAX_FACE_FAILURES) emptyList() else it.getOrNull() }
                // null = not answered (model still downloading, dictionary importing) or an exception: not cached, asked again after 5 s of draws;
                // the model finishing its download calls clear(), which redraws every page. The 3rd exception for a text is an answer (none): cached.
                if (faces != null) faceCache.put(key, faces) else { notReadyUntil = System.currentTimeMillis() + NOT_READY_MS; android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ ready() }, NOT_READY_MS) } // one redraw when the window ends, so a static page gets its faces
                asking.remove("faces:$key")
                if (!faces.isNullOrEmpty()) ready()
            }
        }
        return null
    }

    /** The Japanese title of the manga being read: kumapie gives faces only to its characters (null: any of that name). */
    @Volatile private var work: String? = null
    private val works = ConcurrentHashMap<String, String>()
    private val faceFailures = ConcurrentHashMap<String, Int>() // exceptions per faces key; cleared with the caches
    private const val MAX_FACE_FAILURES = 3
    @Volatile private var readingTitle = ""
    private val aniListFailedAt = ConcurrentHashMap<String, Long>()
    private const val ANILIST_RETRY_MS = 5 * 60_000L
    private val JAPANESE = Regex("[\\u3040-\\u30ff\\u4e00-\\u9fff]")

    /**
     * The reader opened [title]. Its Japanese title: the description's first line when that is one (the Real-Debrid
     * import puts AniList's there), the title itself when Japanese, else AniList's best match, asked once per run.
     */
    fun reading(context: Context, title: String, description: String?, mangaId: Long = 0L, onNoted: () -> Unit = {}) {
        val first = description?.lineSequence()?.firstOrNull()?.trim()
        work = listOfNotNull(first, title).firstOrNull { it.length <= 60 && '。' !in it && JAPANESE.containsMatchIn(it) }
            ?: works[title]?.takeIf { it.isNotEmpty() } // "": AniList had no match
        readingTitle = title
        Log.i("KumapieColours", "reading $title: work $work, splitter ${colourer(context).let { japanese!!.run { (if (splitterReady) "jiten" else if (isReady) "sudachi" else "no dictionary") + " ($splitterState)" } }}")
        warm()
        if (title.isBlank()) return
        // the character dictionary's set of works: noted once the Japanese title is known (the plain title first would add a second entry for the same manga)
        work?.let { CharacterDictionary.note(context.applicationContext, it, mangaId); onNoted(); return }
        if (works[title] == "") return // AniList said no match: not asked again, not noted again
        if (System.currentTimeMillis() - (aniListFailedAt[title] ?: 0L) < ANILIST_RETRY_MS) return // failed a moment ago: not hammered
        val app = context.applicationContext // not the Activity: the queued task must not hold it
        worker.execute {
            val answer = runCatching { aniListNative(title) }.onFailure { Log.w("KumapieColours", "AniList: $it") }
            if (answer.isFailure) { aniListFailedAt[title] = System.currentTimeMillis(); return@execute } // transient: nothing noted, the next open asks again
            val native = answer.getOrNull()
            works[title] = native.orEmpty()
            native?.let { if (readingTitle == title) work = it; Log.i("KumapieColours", "reading $title: AniList says $it") }
            CharacterDictionary.note(app, native ?: title, mangaId); onNoted() // AniList has no match: the title it is
        }
    }

    private val warmed = java.util.concurrent.atomic.AtomicBoolean()

    /** Home is on screen: [warm] now, so the splitter is loaded before the reader's first lookup. */
    fun warmUp(context: Context) { if (enabled(context)) { colourer(context); warm() } }

    /**
     * Loads the splitter (Jiten ~3 s on the Tab S7+, else Sudachi) once per run, from Home ([warmUp]) or when a volume opens, on its
     * own thread at normal priority (at MIN_PRIORITY it took 6.6 s beside the page decode): the first lookup's card state and colour
     * index waited for that load (3.2 s, 2026-12-02). Without a dictionary words() is null: no download.
     */
    private fun warm() {
        val model = japanese?.takeIf { it.isReady || it.splitterReady } ?: return // no dictionary yet: the first lookup loads it after the download
        if (!warmed.compareAndSet(false, true)) return
        Thread({
            val t0 = android.os.SystemClock.elapsedRealtime()
            runCatching { model.words("あ") }
            Log.i("KumahonTiming", "splitter warm: ${android.os.SystemClock.elapsedRealtime() - t0} ms")
        }, "kumahon-splitter-warm").apply { isDaemon = true }.start()
    }

    private fun aniListNative(title: String): String? {
        val query = "query(\$q: String) { Media(search: \$q, type: MANGA) { title { native } } }"
        val body = JSONObject().put("query", query).put("variables", JSONObject().put("q", title)).toString()
        val c = java.net.URL("https://graphql.anilist.co").openConnection() as java.net.HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("Accept", "application/json")
        c.outputStream.use { it.write(body.toByteArray()) }
        if (c.responseCode == 404) return null // no match
        val json = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        return json.getJSONObject("data").optJSONObject("Media")?.optJSONObject("title")?.optString("native")?.takeIf { it.isNotBlank() }
    }

    @Volatile private var notReadyUntil = 0L
    private const val NOT_READY_MS = 5_000L
    private val missLogged = ConcurrentHashMap.newKeySet<String>() // texts whose not-ready miss was logged (cleared with the caches)

    private fun missOnce(text: String): Boolean { if (missLogged.size > 500) missLogged.clear(); return missLogged.add(text) }

    private fun ownFaces(context: Context, text: String, work: String?, stamp: Long): List<Face>? {
        colourer(context) // creates [japanese]
        val model = japanese!!
        val words = model.words(text) ?: run { download(context); if (missOnce(text)) Log.d("KumapieColours", "ownFaces: Japanese model not ready"); return null }
        val hits = CharacterDictionary.faces(context, text, words, work, model::autoKnownName, model::commonWord) ?: run { if (missOnce(text)) Log.d("KumapieColours", "ownFaces: character dictionary not ready"); return null }
        Log.d("KumapieColours", "ownFaces: ${text.length} chars, ${words.size} tokens, ${hits.size} hits, work $work")
        if (Log.isLoggable("KumapieColours", Log.VERBOSE)) Log.d("KumapieColours", "ownFaces: \"${text.take(40)}\" [${words.joinToString(" ") { "${it.surface}/${it.base}/${it.begin}" }}], hits ${hits.map { it.name + "@" + it.start }}")
        return hits.mapNotNull { hit ->
            val key = "$stamp\n${work.orEmpty()}\n${hit.name}"
            val picture = pictures[key]
                ?: android.graphics.BitmapFactory.decodeByteArray(hit.portrait, 0, hit.portrait.size)?.let(::circle)?.also { pictures[key] = it }
                ?: return@mapNotNull null
            Face(hit.start, picture)
        }
    }

    private fun askFaces(context: Context, text: String, work: String?): List<Face> {
        val authority = KumapieLink.authority(context) ?: return emptyList()
        val out = ArrayList<Face>()
        val args = if (work == null) arrayOf(text) else arrayOf(text, work)
        context.contentResolver.query(Uri.parse("content://$authority/faces"), null, null, args, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(2)
                val picture = pictures["${work.orEmpty()}\n$name"] ?: context.contentResolver
                    .openInputStream(Uri.parse("content://$authority/face?name=" + Uri.encode(name) +
                        (work?.let { "&work=" + Uri.encode(it) } ?: "")))
                    ?.use { android.graphics.BitmapFactory.decodeStream(it) }?.let(::circle)
                    ?.also { pictures["${work.orEmpty()}\n$name"] = it } ?: continue
                out += Face(c.getInt(0), picture)
            }
        }
        if (out.isNotEmpty()) Log.d("KumapieColours", "faces: ${out.size} in ${text.length} chars, work $work")
        return out
    }

    /** The top square of a portrait (the face), as a circle. */
    private fun circle(src: android.graphics.Bitmap): android.graphics.Bitmap {
        val size = minOf(src.width, src.height)
        val out = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val shader = android.graphics.BitmapShader(src, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
        shader.setLocalMatrix(android.graphics.Matrix().apply { setTranslate(-(src.width - size) / 2f, 0f) })
        paint.shader = shader
        android.graphics.Canvas(out).drawCircle(size / 2f, size / 2f, size / 2f, paint)
        return out
    }

    /**
     * Instant repaint at the press: every cached text's rows that read [word] or [matched] get [state] ("b" blue after a mine, "k" white after a
     * rating; "k" has no colour) and the pages redraw. The real colours follow from the store with [clear] once the write is done (or failed).
     */
    fun paintNow(word: String, matched: String, state: String) {
        val t0 = android.os.SystemClock.elapsedRealtime()
        val names = setOf(word, matched).filter { it.isNotBlank() }
        if (names.isEmpty()) return
        for ((text, e) in cache.snapshot()) {
            val rows = e.rows ?: continue
            if (rows.none { (s, l, _) -> text.substring(s.coerceIn(0, text.length), (s + l).coerceIn(0, text.length)) in names }) continue
            entry(text, rows.map { r -> if (text.substring(r.first.coerceIn(0, text.length), (r.first + r.second).coerceIn(0, text.length)) in names) Triple(r.first, r.second, state) else r })
        }
        redraws.forEach { it() }
        Log.i("KumahonTiming", "repaint timing ${android.os.SystemClock.elapsedRealtime() - t0} ms (paintNow $state)")
    }

    /** Forgets every text's colours (and the colourer's view of the store): after a sync, a rating, Undo or a new card the next draw colours again. */
    fun clear() { cache.evictAll(); faceCache.evictAll(); faceFailures.clear(); missLogged.clear(); notReadyUntil = 0; colourer?.reload(); redraws.forEach { it() } }

    /**
     * Colours [text] with [WordColourer] and caches the answer. Until the dictionary is here (its download starts) kumapie's own
     * answer when its provider is present ([askKumapie]), else null. Null (nothing cached) when colouring is off. Blocking.
     */
    private fun ask(context: Context, text: String): Entry? {
        if (!enabled(context)) return null
        val colouring = colourer(context)
        val model = japanese ?: return null
        if (!model.isReady) { download(context); return askKumapie(context, text) }
        if (model.splitterWanted()) download(context) // Jiten's files still to come (or a day since the release was read): fetched meanwhile
        val rows = runCatching { colouring.rows(text).map { Triple(it.start, it.length, it.state) } }
            .onFailure { Log.w("KumapieColours", "own colours failed: $it") }.getOrNull() ?: return null
        return entry(text, rows)
    }

    private fun entry(text: String, rows: List<Triple<Int, Int, String>>?): Entry {
        val colours = rows?.let {
            IntArray(text.length).also { out ->
                for ((start, length, status) in it) {
                    val colour = COLOURS[status] ?: continue
                    for (i in maxOf(start, 0) until minOf(start + length, text.length)) out[i] = colour
                }
            }
        }
        return Entry(rows, colours, System.currentTimeMillis()).also { cache.put(text, it) }
    }

    /** kumapie's provider colours for [text] (rows start, length, status), while the own dictionary is missing; null when it can't answer. Blocking. */
    private fun askKumapie(context: Context, text: String): Entry? {
        val rows = runCatching<List<Triple<Int, Int, String>>?> {
            val authority = KumapieLink.authority(context) ?: return@runCatching null
            buildList<Triple<Int, Int, String>> {
                context.contentResolver.query(Uri.parse("content://$authority/colours"), null, null, arrayOf(text), null)?.use { c ->
                    while (c.moveToNext()) add(Triple(c.getInt(0), c.getInt(1), c.getString(2)))
                }
            }
        }.onFailure { Log.w("KumapieColours", "kumapie didn't answer: $it") }.getOrNull() ?: return null
        return entry(text, rows)
    }
}
