package eu.kanade.tachiyomi.ui.reader.viewer

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import kumahon.upscale.Upscaler
import okio.Buffer
import tachiyomi.core.common.util.system.ImageUtil
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import kotlin.concurrent.thread

/**
 * "Sharper pages": a low-resolution page is redrawn at twice its size ([Upscaler]) and kept in the cache folder.
 * A redraw takes 5-20 seconds even on a good tablet GPU, so the reader never waits for it: the page is shown as
 * it is, redrawn in the background, and the caller is told when the sharper one can be loaded. The pages that
 * come next are redrawn ahead of the reader ([prepare]).
 * Whatever goes wrong, the page stays as it is.
 */
object PageUpscaler {

    /** Pages whose shorter side is larger than this are already sharp enough on a tablet. */
    private const val MAX_SHORT_SIDE = 1200

    /** Slivers have less picture than the context the model reads around a tile. */
    private const val MIN_SHORT_SIDE = 64

    /** Larger pages (long strips) would need too much memory at twice their size. */
    private const val MAX_PIXELS = 2_100_000

    private const val CACHE_BYTES = 600L * 1024 * 1024

    /**
     * Pages waiting for the one worker. With more, the last one is dropped: that is the page furthest ahead.
     * ponytail: a dropped page that a view asked for is only asked for again when that view loads it again.
     */
    private const val MAX_WAITING = 12

    private const val TAG = "KumahonUpscale"

    private val prefs: ReaderPreferences by lazy { Injekt.get() }

    /** [onReady]: every page view that asked for this page (read and changed under [lock]). */
    private class Job(val key: String, val file: File, val image: Buffer, val model: Upscaler.Model, val onReady: MutableList<() -> Unit>)

    private val lock = Object()
    private val waiting = ArrayDeque<Job>()
    private val failed = HashSet<String>()

    /** Pages already read for [prepare] (see [firstAsk]). */
    private val asked = HashSet<String>()
    private var working: Job? = null
    private var worker: Thread? = null

    val enabled: Boolean
        get() = prefs.sharperPages().get()

    fun shouldUpscale(width: Int, height: Int): Boolean =
        minOf(width, height) in MIN_SHORT_SIDE..MAX_SHORT_SIDE && width.toLong() * height <= MAX_PIXELS

    private fun model(): Upscaler.Model {
        val denoise = prefs.sharperPagesDenoise().get()
        return when {
            prefs.sharperPagesFast().get() -> if (denoise) Upscaler.FAST_DENOISE else Upscaler.FAST
            else -> if (denoise) Upscaler.CUGAN_DENOISE else Upscaler.CUGAN
        }
    }

    /**
     * [image] itself, or its sharper version when that is in the cache. When the switch is on and the page is a
     * low-resolution one that has no sharper version yet, it is made in the background and [onReady] is called
     * (on the worker thread) once loading the page again would give it.
     */
    fun maybe(context: Context, image: Buffer, onReady: () -> Unit): Buffer =
        pair(context, image, null, onReady).first

    /**
     * The two pages of a spread: both sharper or both as they are, so that they keep the same size next to each
     * other. [onReady] is called when a missing sharper version has been made.
     */
    fun pair(context: Context, image: Buffer, image2: Buffer?, onReady: () -> Unit): Pair<Buffer, Buffer?> {
        val original = image to image2
        return try {
            if (!enabled) return original
            val model = model()
            // Both are asked for before deciding, so that the second page is not queued only after the first is done.
            val first = lookUp(context, image, model, onReady, first = true)
            val second = image2?.let { lookUp(context, it, model, onReady, first = true) }
            if (first == null || (image2 != null && second == null)) original else first to second
        } catch (e: Throwable) {
            // OutOfMemoryError and a missing native library included: the reader must still open the page.
            Log.w(TAG, "page left as it is", e)
            original
        }
    }

    /** The pages the reader reaches next, in reading order: redrawn after everything a page view asked for. */
    fun prepare(context: Context, images: List<Buffer>) {
        try {
            if (!enabled) return
            val model = model()
            images.forEach { lookUp(context, it, model, null, first = false) }
        } catch (e: Throwable) {
            Log.w(TAG, "nothing prepared ahead", e)
        }
    }

    /**
     * The sharper version from the cache; null when the page does not get one or it is not made yet. Then it is
     * queued: before the other waiting pages when [first] (a page on screen), behind them otherwise.
     */
    private fun lookUp(context: Context, image: Buffer, model: Upscaler.Model, onReady: (() -> Unit)?, first: Boolean): Buffer? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(image.peek().inputStream(), null, bounds)
        if (!shouldUpscale(bounds.outWidth, bounds.outHeight)) return null
        // Animated pages would lose their animation.
        if (ImageUtil.isAnimatedAndSupported(image.peek())) return null

        val key = image.sha256().hex() + "-" + model.asset.substringAfterLast('/')
        val file = File(File(context.cacheDir, "sharper_pages"), "$key.jpg")
        fun cached(): Buffer? {
            if (file.length() == 0L) return null
            file.setLastModified(System.currentTimeMillis())
            return Buffer().apply { file.inputStream().use { readFrom(it) } }
        }
        cached()?.let { return it }
        synchronized(lock) {
            // The worker may have finished this page since the look above.
            cached()?.let { return it }
            if (key in failed) return null
            val known = working?.takeIf { it.key == key } ?: waiting.firstOrNull { it.key == key }
            val job = known ?: Job(key, file, image.clone(), model, mutableListOf())
            if (onReady != null && onReady !in job.onReady) job.onReady.add(onReady)
            if (job !== working) {
                if (first) {
                    waiting.remove(job)
                    waiting.addFirst(job)
                } else if (known == null) {
                    waiting.addLast(job)
                }
            }
            while (waiting.size > MAX_WAITING) waiting.removeLast()
            if (known == null) Log.i(TAG, "queued ${bounds.outWidth}x${bounds.outHeight} ${if (first) "on screen" else "ahead"}, ${waiting.size} waiting")
            if (worker == null) worker = thread(name = "sharper-pages", isDaemon = true) { work(context.applicationContext) }
            lock.notifyAll()
        }
        return null
    }

    /**
     * Redrawing heats a tablet (Tab S7+: thermal status 2 after a minute of large pages), so nothing is redrawn
     * unless the app is in front and the device is cool; the pages are asked for again when they are next loaded.
     */
    private fun mayWork(context: Context): String? {
        val state = ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }
        if (state.importance != ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return "the app is not in front"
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
                synchronized(lock) { working = null }
            }
        }
    }

    private fun workOnce(context: Context) {
        val job = synchronized(lock) {
            working = null
            while (waiting.isEmpty()) lock.wait()
            val why = mayWork(context)
            if (why != null) {
                Log.i(TAG, "paused, $why: ${waiting.size} waiting pages dropped")
                waiting.clear()
                asked.clear()
                null
            } else {
                // A page queued before the model was changed in the settings would be redrawn for nothing.
                val current = model()
                waiting.removeAll { it.model != current }
                waiting.removeFirstOrNull()?.also { working = it }
            }
        } ?: return
        val made = try {
            redraw(context, job)
        } catch (e: Throwable) {
            Log.w(TAG, "page left as it is", e)
            false
        }
        // A page that failed while the app was leaving the front or the device got warm gets another try later.
        val forGood = !made && mayWork(context) == null
        val waitingViews = synchronized(lock) {
            working = null
            if (forGood) failed += job.key
            job.onReady.toList()
        }
        if (made) waitingViews.forEach { it() }
    }

    /**
     * True the first time a page ([id]: any name for it) is asked for ahead. Every page view prepares the next
     * pages, so without this each page file was read and hashed several times per page turn.
     */
    fun firstAsk(id: String): Boolean = synchronized(lock) { asked.add(id) }

    /** The reader was closed: nothing that still waits is redrawn. */
    fun cancelAll() {
        synchronized(lock) {
            waiting.clear()
            asked.clear()
        }
    }

    private fun redraw(context: Context, job: Job): Boolean {
        val start = SystemClock.elapsedRealtime()
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val src = BitmapFactory.decodeStream(job.image.inputStream(), null, options)
            ?: return false.also { Log.w(TAG, "page could not be decoded") }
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
        val out = try {
            // Without a real GPU Real-CUGAN needs about a minute a page on the CPU: the light model does the work.
            // ponytail: the result is kept under the asked model's name; fine while a device's GPU cannot change.
            val model = when {
                Upscaler.hasGpu -> job.model
                job.model == Upscaler.CUGAN -> Upscaler.FAST
                job.model == Upscaler.CUGAN_DENOISE -> Upscaler.FAST_DENOISE
                else -> job.model
            }
            Upscaler.upscale(context, page, model)
        } finally {
            page.recycle()
        } ?: return false.also { Log.w(TAG, "$size: the model gave nothing") }

        val dir = job.file.parentFile!!
        dir.mkdirs()
        val tmp = File(dir, job.file.name + ".tmp")
        tmp.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        out.recycle()
        if (!tmp.renameTo(job.file)) return false.also { Log.w(TAG, "$size: could not be saved") }
        Log.i(TAG, "$size ${job.model.asset} gpu=${Upscaler.onGpu} ${SystemClock.elapsedRealtime() - start} ms")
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
