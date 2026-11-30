package eu.kanade.tachiyomi.ui.reader.viewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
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
 * "Sharper pages": a low-resolution page is redrawn at twice its size (Real-CUGAN, [Upscaler]) and kept in the
 * cache folder. A redraw takes seconds even on a good tablet GPU, so the reader never waits for it: the page is
 * shown as it is, redrawn in the background, and the caller is told when the sharper one can be loaded.
 * Whatever goes wrong, the page stays as it is.
 */
object PageUpscaler {

    /** Pages whose shorter side is larger than this are already sharp enough on a tablet. */
    private const val MAX_SHORT_SIDE = 1100

    /** Slivers have less picture than the context the model reads around a tile. */
    private const val MIN_SHORT_SIDE = 64

    /** Larger pages (long strips) would need too much memory at twice their size. */
    private const val MAX_PIXELS = 1_800_000

    private const val CACHE_BYTES = 400L * 1024 * 1024

    /** Pages waiting for the one worker; with more, the oldest request is dropped (he has flipped past it). */
    private const val MAX_WAITING = 4

    private const val TAG = "KumahonUpscale"

    private val prefs: ReaderPreferences by lazy { Injekt.get() }

    /** [onReady]: every page view that asked for this page (read and changed under [lock]). */
    private class Job(val key: String, val file: File, val image: Buffer, val model: Upscaler.Model, val onReady: MutableList<() -> Unit>)

    private val lock = Object()
    private val waiting = ArrayDeque<Job>()
    private val failed = HashSet<String>()
    private var working: Job? = null
    private var worker: Thread? = null

    fun shouldUpscale(width: Int, height: Int): Boolean =
        minOf(width, height) in MIN_SHORT_SIDE..MAX_SHORT_SIDE && width.toLong() * height <= MAX_PIXELS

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
            if (!prefs.sharperPages().get()) return original
            val denoise = prefs.sharperPagesDenoise().get()
            val model = when {
                prefs.sharperPagesFast().get() -> if (denoise) Upscaler.FAST_DENOISE else Upscaler.FAST
                else -> if (denoise) Upscaler.CUGAN_DENOISE else Upscaler.CUGAN
            }
            val first = lookUp(context, image, model, onReady) ?: return original
            if (image2 == null) return first to null
            val second = lookUp(context, image2, model, onReady) ?: return original
            first to second
        } catch (e: Throwable) {
            // OutOfMemoryError and a missing native library included: the reader must still open the page.
            Log.w(TAG, "page left as it is", e)
            original
        }
    }

    /** The sharper version from the cache; null when the page does not get one or it is not made yet (then queued). */
    private fun lookUp(context: Context, image: Buffer, model: Upscaler.Model, onReady: () -> Unit): Buffer? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(image.peek().inputStream(), null, bounds)
        if (!shouldUpscale(bounds.outWidth, bounds.outHeight)) return null
        // Animated pages would lose their animation.
        if (ImageUtil.isAnimatedAndSupported(image.peek())) return null

        val key = image.sha256().hex() + "-" + model.asset.substringAfterLast('/')
        val file = File(File(context.cacheDir, "sharper_pages"), "$key.jpg")
        if (file.length() > 0) {
            file.setLastModified(System.currentTimeMillis())
            return Buffer().apply { file.inputStream().use { readFrom(it) } }
        }
        synchronized(lock) {
            if (key in failed) return null
            val known = working?.takeIf { it.key == key } ?: waiting.firstOrNull { it.key == key }
            known?.onReady?.add(onReady)
            if (known !== working || known == null) {
                // The page asked for last is the one on screen: it goes first.
                known?.let { waiting.remove(it) }
                waiting.addFirst(known ?: Job(key, file, image.clone(), model, mutableListOf(onReady)))
            }
            while (waiting.size > MAX_WAITING) waiting.removeLast()
            if (worker == null) worker = thread(name = "sharper-pages", isDaemon = true) { work(context.applicationContext) }
        }
        return null
    }

    private fun work(context: Context) {
        while (true) {
            val job = synchronized(lock) {
                working = null
                waiting.removeFirstOrNull()?.also { working = it } ?: run {
                    worker = null
                    return
                }
            }
            val made = try {
                redraw(context, job)
            } catch (e: Throwable) {
                Log.w(TAG, "page left as it is", e)
                false
            }
            val waitingViews = synchronized(lock) {
                working = null
                if (!made) failed += job.key
                job.onReady.toList()
            }
            if (made) waitingViews.forEach { it() }
        }
    }

    private fun redraw(context: Context, job: Job): Boolean {
        val start = SystemClock.elapsedRealtime()
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val src = BitmapFactory.decodeStream(job.image.inputStream(), null, options) ?: return false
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
            Upscaler.upscale(context, page, job.model)
        } finally {
            page.recycle()
        } ?: return false

        val dir = job.file.parentFile!!
        dir.mkdirs()
        val tmp = File(dir, job.file.name + ".tmp")
        tmp.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        out.recycle()
        if (!tmp.renameTo(job.file)) return false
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
