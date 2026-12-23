package eu.kanade.tachiyomi.ui.reader.viewer

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import chimahon.reader.SharpenedPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kumahon.upscale.Upscaler
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import tachiyomi.core.common.util.system.ImageUtil
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * "Sharper pages": a low-resolution page is redrawn at twice its size ([Upscaler]) and kept in the cache folder.
 * A redraw takes 5-20 seconds even on a good tablet GPU, so the reader never waits for it: the page is shown as
 * it is, redrawn in the background, and the caller is told when the sharper one can be loaded. The pages that
 * come next are redrawn ahead of the reader ([prepare]).
 * Whatever goes wrong, the page stays as it is.
 */
object PageUpscaler {

    /**
     * Pages whose shorter side is larger than the setting are left alone. 800 by default: on a Tab S7+ a 650x912
     * page takes 5 s, which keeps up with reading; a 1125x1600 page takes 16 s, which does not (his test, 1.4.41).
     */
    const val DEFAULT_MAX_SHORT_SIDE = 800

    /** Slivers have less picture than the context the model reads around a tile. */
    private const val MIN_SHORT_SIDE = 64

    /** Larger pages (long strips) would need too much memory at twice their size. */
    private const val MAX_PIXELS = 2_100_000
    /** "No limit" (any width, [Int.MAX_VALUE]): pages up to twice the pixels (about 1500 x 2800), still bounded so a 2x copy fits in memory. */
    private const val MAX_PIXELS_NO_LIMIT = 4_200_000

    private const val CACHE_BYTES = 600L * 1024 * 1024

    /**
     * Pages waiting for the one worker. With more, the one furthest from the page being read is dropped ([rank]).
     * ponytail: a dropped page that a view asked for is only asked for again when that view loads it again.
     */
    private const val MAX_WAITING = 5

    /**
     * How long a redraw on this device leaves the GPU alone after the last touch or pager move (menus, popups and
     * flings lagged while it ran). A tile in progress still ends first (about 0.2 s).
     * ponytail: a finger held perfectly still sends no events, so the redraw goes on under it after this time.
     */
    private const val REST_MS = 2000

    private const val TAG = "KumahonUpscale"

    private const val PC_RETRY_MS = 60_000L

    private val prefs: ReaderPreferences by lazy { Injekt.get() }

    private const val MAX_EXPORT_PIXELS = 12_000_000

    private const val KEEP_EXPORTS = 4

    private class Export(val image: Buffer, val model: Upscaler.Model) {
        val done = CompletableDeferred<Bitmap?>()
    }

    private val exports = ArrayDeque<Export>()

    fun exportSeconds(width: Int, height: Int): Int =
        45 * ((width.toLong() * height + 1_999_999) / 2_000_000).toInt().coerceIn(1, 6)

    fun canExport(width: Int, height: Int): Boolean =
        minOf(width, height) >= MIN_SHORT_SIDE && width.toLong() * height <= MAX_EXPORT_PIXELS

    suspend fun export(context: Context, image: Buffer): File? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(image.peek().inputStream(), null, bounds)
        if (!canExport(bounds.outWidth, bounds.outHeight) || ImageUtil.isAnimatedAndSupported(image.peek())) {
            null
        } else {
            val dir = File(context.cacheDir, "sharper_export").apply { mkdirs() }
            val hash = image.sha256().hex()
            val picked = modelName(prefs.sharperPagesModel().get())
            (if (pc().isNotEmpty()) exportOnPc(image, picked, File(dir, "$hash-pc-${SharpenedPage.cacheName(picked)}.png")) else null)
                ?: exportHere(context.applicationContext, image, tabletModel(picked), dir, hash)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Log.w(TAG, "page exported as it is", e)
        null
    }

    private fun exportOnPc(image: Buffer, picked: String, file: File): File? {
        if (file.length() > 0) return file
        val start = SystemClock.elapsedRealtime()
        return try {
            pcClient.newCall(pcRequest(image, picked, "&format=png&priority=1")).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "export: the PC answered ${response.code} ${response.body.string().take(120)}")
                    return null
                }
                if (!SharpenedPage.accepts(picked, response.header(SharpenedPage.ALIGNMENT_HEADER))) return null
                val bytes = response.body.bytes()
                if (ImageUtil.findImageType(bytes.inputStream()) == ImageUtil.ImageType.PNG) {
                    keepExport(file) { it.write(bytes) }
                } else {
                    val page = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
                    keepPng(file, page)
                }
            }.also { Log.i(TAG, "export pc/$picked ${SystemClock.elapsedRealtime() - start} ms") }
        } catch (e: Exception) {
            Log.w(TAG, "export: no page from the PC: ${e.message}")
            null
        }
    }

    private suspend fun exportHere(context: Context, image: Buffer, model: Upscaler.Model, dir: File, hash: String): File? {
        val file = File(dir, "$hash-${model.asset.substringAfterLast('/')}.png")
        if (file.length() > 0) return file
        val export = Export(image.clone(), model)
        synchronized(lock) {
            exports.add(export)
            if (worker == null) worker = thread(name = "sharper-pages", isDaemon = true) { work(context) }
            lock.notifyAll()
        }
        return export.done.await()?.let { keepPng(file, it) }
    }

    private fun keepPng(file: File, page: Bitmap): File? = try {
        keepExport(file) { page.compress(Bitmap.CompressFormat.PNG, 100, it) }
    } finally {
        page.recycle()
    }

    private fun keepExport(file: File, write: (OutputStream) -> Unit): File? {
        val tmp = File.createTempFile("export", ".tmp", file.parentFile)
        try {
            tmp.outputStream().use(write)
            if (!tmp.renameTo(file)) return null
        } finally {
            tmp.delete()
        }
        file.parentFile?.listFiles { f -> f.name.endsWith(".png") }?.sortedByDescending { it.lastModified() }?.drop(KEEP_EXPORTS)?.forEach { it.delete() }
        return file
    }

    /**
     * [onReady]: every page view that asked for this page (read and changed under [lock]).
     * [keep]: a page of "Sharpen this volume": never dropped for room or for a pause.
     */
    private class Job(
        val key: String,
        val file: File,
        val image: Buffer,
        val model: Upscaler.Model,
        var index: Int,
        val onReady: MutableList<() -> Unit>,
        var keep: Boolean,
    ) {
        /** A job of [compare]: told (made, redraw ms, the PC did not answer) when it ends; never dropped for a model change. */
        var onDone: ((Boolean, Long, Boolean) -> Unit)? = null

        /** Only Compare wants it: false once reading or "Sharpen this volume" asked for the same page (then Close keeps it). */
        var compareOnly = false
    }

    private val lock = Object()
    private val waiting = ArrayDeque<Job>()
    private val failed = HashSet<String>()

    /** Pages already read for [prepare] (see [firstAsk]). */
    private val asked = HashSet<String>()
    private var working: Job? = null
    private var worker: Thread? = null

    val enabled: Boolean
        get() = prefs.sharperPages().get()

    fun shouldUpscale(width: Int, height: Int, maxShortSide: Int = DEFAULT_MAX_SHORT_SIDE): Boolean =
        minOf(width, height) in MIN_SHORT_SIDE..maxShortSide &&
            width.toLong() * height <= if (maxShortSide == Int.MAX_VALUE) MAX_PIXELS_NO_LIMIT else MAX_PIXELS

    /** Index (in its volume) of the page being read. */
    @Volatile
    private var reading = 0

    /**
     * The page being read first, then the pages after it in reading order, then the ones before it.
     * ponytail: indexes of two volumes are mixed for a moment at a volume change; the queue is 5 pages long.
     */
    private fun rank(job: Job): Int = if (job.index >= reading) job.index - reading else 1000 + reading - job.index

    /** Pixel sizes of the pages looked at lately, by index in the volume. */
    private val sizes = object : LinkedHashMap<Int, String>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, String>?) = size > 40
    }

    /** "1125 × 1600" for the page being read, when it was looked at (the settings panel shows it). */
    fun readingSize(): String? = synchronized(sizes) { sizes[reading] }

    /** Pages of the volume being read (given by the pager, dropped when the reader closes). */
    @Volatile
    private var volume: List<ReaderPage>? = null

    /** The reader shows the page with this index of these [pages] now. */
    fun reading(index: Int, pages: List<ReaderPage>?) {
        // another volume is read now: a run on the one before would work for nobody
        if (volume != null && pages !== volume) stopVolume()
        reading = index
        volume = pages
        moved()
    }

    /** "Sharpen this volume": pages done and pages in all; null while it does not run. */
    val volumeProgress = MutableStateFlow<Pair<Int, Int>?>(null)

    /** True after a run stopped because the PC did not answer; cleared when a run starts or is stopped. */
    val volumePcSilent = MutableStateFlow(false)

    /** Set by the worker: the last page sent to the PC got no answer at all (off, asleep, another network). */
    @Volatile
    private var pcSilent = false

    enum class Step { DONE, SKIPPED, STOP }

    /** What "Sharpen this volume" does after a page: [queued] = it had to be redrawn, [made] = its redraw is on disk. */
    fun volumeStep(queued: Boolean, made: Boolean, pcSilent: Boolean): Step = when {
        !queued || made -> Step.DONE
        pcSilent -> Step.STOP
        else -> Step.SKIPPED
    }

    /** Changes when a volume run starts or is stopped: an older run sees it and ends. */
    @Volatile
    private var volumeRun = 0

    /**
     * Every page from the one being read to the end of the volume is redrawn, one after another, large pages too
     * (the width limit of the live mode does not count here). Pages asked for by the reader still go first.
     * It stops when the reader closes, and waits like everything else while the device is warm or the app is not
     * in front. On a Tab S7+ a volume of 1125x1600 pages takes about half an hour.
     */
    fun sharpenVolume(context: Context) {
        val pages = volume ?: return
        val from = reading
        val todo = pages.filter { it.index >= from }
        // Called on the main thread. The volume stays open until the run ends: a page of an archive (cbz, rar,
        // epub) read after the reader closed that archive is a read of unmapped memory, which ends the app.
        // ref / unref are not thread-safe, so both happen on the main thread.
        val chapter = todo.firstOrNull()?.chapter ?: return
        chapter.ref()
        val run = synchronized(lock) {
            volumeProgress.value = 0 to todo.size
            volumePcSilent.value = false
            pcSilent = false
            ++volumeRun
        }
        val app = context.applicationContext
        thread(name = "sharper-volume", isDaemon = true) {
            try {
                var done = 0
                todo.forEach { page ->
                    if (run != volumeRun) return@thread
                    if (chapter.pageLoader?.isRecycled != false) return@thread
                    // a page the reader has not loaded yet (a source on the network) has no stream: left out
                    val image = page.stream?.let { open -> runCatching { open().use { Buffer().readFrom(it) } }.getOrNull() }
                    var key: String? = null
                    if (image != null) {
                        lookUp(app, image, model(), null, page.index, pages, maxSide = Int.MAX_VALUE, keep = true, queued = { key = it })
                    }
                    key?.let { waitingFor ->
                        synchronized(lock) {
                            while (run == volumeRun && (working?.key == waitingFor || waiting.any { it.key == waitingFor })) {
                                lock.wait(1000)
                            }
                        }
                    }
                    // a page the PC did not answer for is not done (nor is one that failed on this device)
                    val made = key?.let { File(File(app.cacheDir, "sharper_pages"), "$it.jpg").length() > 0 } ?: false
                    val step = volumeStep(key != null, made, pcSilent)
                    // under the lock, as stopVolume: a stop between the check and the write would be undone
                    synchronized(lock) {
                        if (run != volumeRun) return@thread
                        if (step == Step.STOP) {
                            volumePcSilent.value = true
                            return@thread
                        }
                        if (step == Step.DONE) volumeProgress.value = ++done to todo.size
                    }
                }
                Log.i(TAG, "volume done: ${todo.size} pages from page $from")
            } catch (e: Throwable) {
                Log.w(TAG, "volume not finished", e)
            } finally {
                synchronized(lock) { if (run == volumeRun) volumeProgress.value = null }
                Handler(Looper.getMainLooper()).post { chapter.unref() }
            }
        }
    }

    fun stopVolume() {
        synchronized(lock) {
            volumeRun++
            volumePcSilent.value = false
            volumeProgress.value = null
            // a Compare's page stays: Compare waits for it (it showed "Making…" for ever once it was dropped here)
            waiting.removeAll { it.keep && it.onReady.isEmpty() && it.onDone == null }
            lock.notifyAll()
        }
    }

    /** A touch or a pager move: a redraw in progress on this device leaves the GPU to the screen for a moment. */
    fun moved() {
        try {
            // with a PC nothing is redrawn here: no rest to set, and the engine's library stays unloaded
            if (worker != null && enabled && pc().isEmpty()) Upscaler.rest(REST_MS)
        } catch (e: Throwable) {
            Log.w(TAG, "no rest", e)
        }
    }

    /** "host:port" of a PC that runs kumahon-sharpen, or empty: then this device redraws the pages itself. */
    private fun pc(): String = prefs.sharperPagesPc().get().trim().substringAfter("://").trimEnd('/')

    /** A model of the PC helper is an [Upscaler.Model] whose asset is "pc/<the helper's model name>". */
    private val Upscaler.Model.onPc: Boolean get() = asset.startsWith("pc/")

    val MODELS = listOf("cugan-clean", "mangajanai48", "illustrationjanai", "waifu2x")

    fun modelName(saved: String): String = when (saved) {
        "fast", "waifu2x" -> "waifu2x"
        "mangajanai48", "illustrationjanai" -> saved
        else -> "cugan-clean"
    }

    fun pcOnly(model: String): Boolean = model == "mangajanai48" || model == "illustrationjanai"

    private fun model() = modelFor(modelName(prefs.sharperPagesModel().get()))

    private fun modelFor(picked: String): Upscaler.Model =
        if (pc().isNotEmpty()) Upscaler.Model("pc/$picked", "", "", 0, true) else tabletModel(picked)

    private fun tabletModel(picked: String): Upscaler.Model = if (picked == "waifu2x") Upscaler.FAST else Upscaler.CUGAN_DENOISE

    @Volatile
    private var pcRetryAt = 0L

    private fun redrawOnPcOrHere(context: Context, job: Job): Boolean {
        val live = job.onDone == null && !job.keep
        if (!live || SystemClock.elapsedRealtime() >= pcRetryAt) {
            if (redrawOnPc(job)) return true
            if (!pcSilent || !live) return false
            pcRetryAt = SystemClock.elapsedRealtime() + PC_RETRY_MS
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(job.image.peek().inputStream(), null, bounds)
        if (!shouldUpscale(bounds.outWidth, bounds.outHeight, prefs.sharperPagesMaxSide().get())) return false
        if (warm(context) != null) return false
        return redraw(context, job, tabletModel(modelName(prefs.sharperPagesModel().get())))
    }

    // Its own plain client: the app's one resolves names over DoH (a home PC's name is not there) and can log headers.
    private val pcClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.MINUTES) // a limited PC (someone plays) can need a while for a page
            // a redirect would carry the code (X-Token) and the page to whatever host the answer names
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private fun pcRequest(image: Buffer, model: String, more: String = ""): Request = Request.Builder()
        .url("http://${pc()}/sharpen?model=$model$more")
        .header("X-Token", prefs.sharperPagesPcToken().get().trim())
        .post(image.clone().readByteArray().toRequestBody())
        .build()

    /** The page as it is on disk goes to the PC, the 2x page comes back as a JPEG. */
    private fun redrawOnPc(job: Job): Boolean {
        val start = SystemClock.elapsedRealtime()
        val response = try {
            pcClient.newCall(pcRequest(job.image, job.model.asset.removePrefix("pc/"))).execute()
        } catch (e: java.io.IOException) {
            // refused, connect timeout, no route, unknown host: nobody answered. A read timeout = a busy PC, not an off one.
            pcSilent = e is java.net.ConnectException || e is java.net.NoRouteToHostException || e is java.net.UnknownHostException ||
                (e is java.net.SocketTimeoutException && e.message?.contains("connect", ignoreCase = true) == true)
            Log.w(TAG, "page ${job.index}: the PC did not answer: ${e.message}")
            return false
        }
        pcSilent = false
        response.use {
            if (!response.isSuccessful) {
                Log.w(TAG, "page ${job.index}: the PC answered ${response.code} ${response.body.string().take(120)}")
                return false
            }
            if (!SharpenedPage.accepts(job.model.asset.removePrefix("pc/"), response.header(SharpenedPage.ALIGNMENT_HEADER))) {
                Log.w(TAG, "Update kumahon-sharpen for aligned JaNai pages")
                return false
            }
            val dir = job.file.parentFile!!
            dir.mkdirs()
            val tmp = File(dir, job.file.name + ".tmp")
            tmp.outputStream().use { out -> response.body.byteStream().copyTo(out) }
            // Only a picture may land in the cache: a wrong address can answer 200 with a web page.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tmp.path, bounds)
            if (bounds.outWidth <= 0 || !tmp.renameTo(job.file)) {
                tmp.delete()
                Log.w(TAG, "page ${job.index}: the PC did not answer with a picture")
                return false
            }
            Log.i(TAG, "page ${job.index} ${job.model.asset} ${SystemClock.elapsedRealtime() - start} ms")
            trim(dir)
            return true
        }
    }

    /**
     * [image] itself, or its sharper version when that is in the cache. When the switch is on and the page is a
     * low-resolution one that has no sharper version yet, it is made in the background and [onReady] is called
     * (on the worker thread) once loading the page again would give it.
     */
    fun maybe(context: Context, image: Buffer, index: Int, pages: List<ReaderPage>?, onReady: () -> Unit): Buffer =
        pair(context, image, null, index, index, pages, pages, onReady).first

    /**
     * The two pages of a spread: both sharper or both as they are, so that they keep the same size next to each
     * other. [onReady] is called when a missing sharper version has been made.
     */
    fun pair(
        context: Context,
        image: Buffer,
        image2: Buffer?,
        index: Int,
        index2: Int,
        /** The volume [index] counts in, and the one [index2] counts in: a spread can join two volumes. */
        pages: List<ReaderPage>?,
        pages2: List<ReaderPage>?,
        onReady: () -> Unit,
    ): Pair<Buffer, Buffer?> {
        val original = image to image2
        return try {
            if (!enabled) return original
            val model = model()
            // Both are asked for before deciding, so that the second page is not queued only after the first is done.
            val first = lookUp(context, image, model, onReady, index, pages)
            val second = image2?.let { lookUp(context, it, model, onReady, index2, pages2) }
            if (first == null || (image2 != null && second == null)) original else first to second
        } catch (e: Throwable) {
            // OutOfMemoryError and a missing native library included: the reader must still open the page.
            Log.w(TAG, "page left as it is", e)
            original
        }
    }

    /** The pages the reader reaches next, each with its index in the volume [pages]. */
    fun prepare(context: Context, images: List<Pair<Int, Buffer>>, pages: List<ReaderPage>?) {
        try {
            if (!enabled) return
            val model = model()
            images.forEach { (index, image) -> lookUp(context, image, model, null, index, pages) }
        } catch (e: Throwable) {
            Log.w(TAG, "nothing prepared ahead", e)
        }
    }

    /**
     * The sharper version from the cache; null when the page does not get one or it is not made yet. Then it is
     * queued; the worker takes the waiting pages in reading order from the page being read ([rank]).
     */
    private fun lookUp(
        context: Context,
        image: Buffer,
        model: Upscaler.Model,
        onReady: (() -> Unit)?,
        index: Int,
        /** The volume [index] counts in. */
        pages: List<ReaderPage>?,
        maxSide: Int = if (model.onPc) Int.MAX_VALUE else prefs.sharperPagesMaxSide().get(),
        keep: Boolean = false,
        /** Told the page's key when it waits to be redrawn (or is being redrawn) after this call. */
        queued: ((String) -> Unit)? = null,
        onDone: ((Boolean, Long, Boolean) -> Unit)? = null,
    ): Buffer? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(image.peek().inputStream(), null, bounds)
        if (bounds.outWidth > 0) synchronized(sizes) { sizes[index] = "${bounds.outWidth} × ${bounds.outHeight}" }
        // too small or too many pixels for any redraw
        if (!shouldUpscale(bounds.outWidth, bounds.outHeight, Int.MAX_VALUE)) return null
        // Animated pages would lose their animation.
        if (ImageUtil.isAnimatedAndSupported(image.peek())) return null

        val key = image.sha256().hex() + "-" + SharpenedPage.cacheName(model.asset.substringAfterLast('/'))
        val file = File(File(context.cacheDir, "sharper_pages"), "$key.jpg")
        fun cached(): Buffer? {
            if (file.length() == 0L) return null
            file.setLastModified(System.currentTimeMillis())
            return Buffer().apply { file.inputStream().use { readFrom(it) } }
        }
        // A page above the live limit is still shown sharp when "Sharpen this volume" made it before.
        cached()?.let { return it }
        if (!shouldUpscale(bounds.outWidth, bounds.outHeight, maxSide)) return null
        synchronized(lock) {
            // The worker may have finished this page since the look above.
            cached()?.let { return it }
            // a Compare asks again on purpose ("Try again")
            if (key in failed) if (onDone == null) return null else failed -= key
            val known = working?.takeIf { it.key == key } ?: waiting.firstOrNull { it.key == key }
            val job = known ?: Job(key, file, image.clone(), model, index, mutableListOf(), keep)
            job.index = index
            job.keep = job.keep || keep
            if (onDone != null) job.onDone = onDone
            // a job Compare made, until anyone else asks for it; Close then drops only these
            job.compareOnly = if (known == null) onDone != null else job.compareOnly && onDone != null
            if (onReady != null && onReady !in job.onReady) job.onReady.add(onReady)
            if (known == null) waiting.add(job)
            while (waiting.size > MAX_WAITING) {
                waiting.remove(waiting.filter { !it.keep }.maxByOrNull(::rank) ?: break)
            }
            queued?.invoke(key)
            if (known == null) Log.i(TAG, "queued page $index (${bounds.outWidth}x${bounds.outHeight}), reading $reading, ${waiting.size} waiting")
            if (worker == null) worker = thread(name = "sharper-pages", isDaemon = true) { work(context.applicationContext) }
            lock.notifyAll()
        }
        return null
    }

    /**
     * Redrawing heats a tablet (Tab S7+: thermal status 2 after a minute of large pages), so nothing is redrawn
     * unless the app is in front and the device is cool; the pages are asked for again when they are next loaded.
     */
    private fun mayWork(context: Context, here: Boolean): String? {
        val state = ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }
        if (state.importance != ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return "the app is not in front"
        return if (here) warm(context) else null
    }

    private fun warm(context: Context): String? {
        val power = context.getSystemService(PowerManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE) {
            return "the device is warm (thermal status ${power.currentThermalStatus})"
        }
        return null
    }

    /**
     * ONE thread for the life of the app, asleep while nothing waits. Seen three times on the Tab S7+ (2026-11-29):
     * when the worker ended with an empty queue and a new thread used the loaded model, that thread span at 100 %
     * CPU for minutes and finished nothing.
     */
    private fun work(context: Context) {
        while (true) {
            // Nothing may escape: an uncaught exception in this thread would end the app.
            try {
                workOnce(context)
            } catch (e: Throwable) {
                Log.w(TAG, "page left as it is", e)
                // the queue is emptied: an error that repeats must not make this loop spin. A Compare hears of its pages.
                val told = synchronized(lock) {
                    val dropped = (waiting + listOfNotNull(working)).mapNotNull { it.onDone }
                    working = null
                    waiting.clear()
                    dropped
                }
                told.forEach { runCatching { it(false, 0, false) } }
            }
        }
    }

    /** Why the worker pauses, as last logged (one log line per pause, not one every ten seconds). */
    @Volatile
    private var pausedFor: String? = null

    /** Why nothing is redrawn now ("the device is warm (thermal status 2)"), or null. Compare shows it. */
    val paused: String? get() = pausedFor

    private fun workOnce(context: Context) {
        val export = synchronized(lock) {
            working = null
            while (waiting.isEmpty() && exports.isEmpty()) lock.wait()
            exports.removeFirstOrNull()
        }
        if (export != null) {
            export.done.complete(runCatching { draw(context, export.image, export.model, forExport = true) }.onFailure { Log.w(TAG, "export failed", it) }.getOrNull())
            return
        }
        val job = synchronized(lock) {
            if (waiting.isEmpty()) return
            val why = mayWork(context, here = pc().isEmpty())
            if (why != null) {
                // Pages a page view waits for are kept (that view will not ask again); pages prepared ahead go.
                waiting.removeAll { it.onReady.isEmpty() && !it.keep }
                asked.clear()
                if (why != pausedFor) Log.i(TAG, "paused, $why: ${waiting.size} pages wait")
                pausedFor = why
                if (waiting.isNotEmpty() && exports.isEmpty()) lock.wait(10_000)
                null
            } else {
                pausedFor = null
                // A page queued before the model was changed in the settings would be redrawn for nothing.
                val current = model()
                waiting.removeAll { it.model != current && it.onDone == null }
                waiting.minByOrNull(::rank)?.also {
                    waiting.remove(it)
                    working = it
                }
            }
        } ?: return
        val start = SystemClock.elapsedRealtime()
        val made = try {
            if (job.model.onPc) redrawOnPcOrHere(context, job) else redraw(context, job, job.model)
        } catch (e: Throwable) {
            Log.w(TAG, "page left as it is", e)
            false
        }
        job.onDone?.let { job.onDone = null; runCatching { it(made, SystemClock.elapsedRealtime() - start, pcSilent) } }
        // A PC that does not answer (off, asleep, another network) must not be asked page after page at once,
        // and its pages are not marked failed: they are asked for again when they are next loaded.
        if (!made && job.model.onPc) Thread.sleep(5_000)
        // A page that failed while the app was leaving the front or the device got warm gets another try later.
        val forGood = !made && !job.model.onPc && mayWork(context, here = true) == null
        val waitingViews = synchronized(lock) {
            working = null
            if (forGood) failed += job.key
            lock.notifyAll() // "Sharpen this volume" waits for its page
            job.onReady.toList()
        }
        if (made) waitingViews.forEach { it() }
    }

    /**
     * True the first time a page ([id]: any name for it) is asked for ahead. Every page view prepares the next
     * pages, so without this each page file was read and hashed several times per page turn.
     */
    fun firstAsk(id: String): Boolean = synchronized(lock) { asked.add(id) }

    /**
     * "Compare on this page": one page's [image] redrawn with the model [picked] (one of [MODELS]),
     * whatever the live settings say and whatever the page's size. Returns the redraw when it is already in the cache;
     * else it is queued and [done] is called (worker thread) with the redraw or null, the redraw's ms and whether the PC
     * did not answer. [done] is also called at once (null) when this page cannot be redrawn at all.
     */
    fun compare(
        context: Context,
        image: Buffer,
        index: Int,
        pages: List<ReaderPage>?,
        picked: String,
        done: (Buffer?, Long, Boolean) -> Unit,
    ): Buffer? {
        val app = context.applicationContext
        val model = modelFor(picked)
        var queued = false
        val ready = lookUp(app, image, model, null, index, pages, Int.MAX_VALUE, true, { queued = true }) { made, ms, silent ->
            done(if (made) lookUp(app, image, model, null, index, pages, Int.MAX_VALUE, true) else null, ms, silent)
        }
        if (ready == null && !queued) done(null, 0, false)
        return ready
    }

    /** Compare closed: what it still waits for is not redrawn (a redraw in progress ends, and stays saved). */
    fun cancelCompare() {
        synchronized(lock) {
            // a page reading or "Sharpen this volume" also waits for stays queued (only Compare stops hearing of it)
            waiting.removeAll { it.compareOnly }
            waiting.forEach { it.onDone = null }
            working?.onDone = null
        }
    }

    /** The reader was closed: nothing that still waits is redrawn. */
    fun cancelAll() {
        volume = null
        synchronized(lock) {
            volumeRun++
            volumeProgress.value = null
            waiting.clear()
            asked.clear()
            lock.notifyAll()
        }
    }

    private fun draw(context: Context, image: Buffer, asked: Upscaler.Model, forExport: Boolean = false): Bitmap? {
        val start = SystemClock.elapsedRealtime()
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val src = BitmapFactory.decodeStream(image.inputStream(), null, options)
            ?: return null.also { Log.w(TAG, "page could not be decoded") }
        // The model knows no transparency: a see-through page is put on white, as paper.
        val page = if (src.config == Bitmap.Config.ARGB_8888 && !src.hasAlpha()) {
            src
        } else {
            Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888).also {
                Canvas(it).apply { drawColor(Color.WHITE) }.drawBitmap(src, 0f, 0f, null)
                src.recycle()
            }
        }
        val size = "${page.width}x${page.height}"
        return try {
            // Without a real GPU Real-CUGAN needs about a minute a page on the CPU: the light model does the work.
            // ponytail: the result is kept under the asked model's name; fine while a device's GPU cannot change.
            val model = when {
                Upscaler.hasGpu -> asked
                asked == Upscaler.CUGAN -> Upscaler.FAST
                asked == Upscaler.CUGAN_DENOISE -> Upscaler.FAST_DENOISE
                else -> asked
            }
            Upscaler.upscale(context, page, model, if (forExport) exportSeconds(page.width, page.height) else 45)
        } finally {
            page.recycle()
        }.also { out ->
            if (out == null) Log.w(TAG, "$size: the model gave nothing")
            else Log.i(TAG, "$size ${asked.asset} gpu=${Upscaler.onGpu} ${SystemClock.elapsedRealtime() - start} ms")
        }
    }

    private fun redraw(context: Context, job: Job, asked: Upscaler.Model): Boolean {
        val out = draw(context, job.image, asked) ?: return false
        val dir = job.file.parentFile!!
        dir.mkdirs()
        val tmp = File(dir, job.file.name + ".tmp")
        tmp.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        out.recycle()
        if (!tmp.renameTo(job.file)) return false.also { Log.w(TAG, "page ${job.index}: could not be saved") }
        Log.i(TAG, "page ${job.index} done")
        trim(dir)
        return true
    }

    /** Oldest pages go first once the folder is over its size. */
    private fun trim(dir: File) {
        val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= CACHE_BYTES) break
            total -= f.length()
            f.delete()
        }
    }
}
