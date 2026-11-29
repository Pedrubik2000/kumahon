package eu.kanade.tachiyomi.ui.reader.viewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import kumahon.upscale.Upscaler
import okio.Buffer
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

/**
 * "Sharper pages": a low-resolution page is redrawn at twice its size (Real-CUGAN, [Upscaler]) before the
 * reader does anything else with it, and the result is kept in the cache folder so a page is worked on once.
 * Whatever goes wrong, the page is shown as it is.
 */
object PageUpscaler {

    /** Pages whose shorter side is larger than this are already sharp enough on a tablet. */
    private const val MAX_SHORT_SIDE = 1100

    /** Larger pages (long strips) would need too much memory at twice their size. */
    private const val MAX_PIXELS = 2_500_000

    private const val CACHE_BYTES = 400L * 1024 * 1024

    private val prefs: ReaderPreferences by lazy { Injekt.get() }

    fun shouldUpscale(width: Int, height: Int): Boolean =
        width > 0 && height > 0 && minOf(width, height) <= MAX_SHORT_SIDE && width.toLong() * height <= MAX_PIXELS

    /** [image] itself, or its sharper version when the switch is on and the page is a low-resolution one. */
    fun maybe(context: Context, image: Buffer): Buffer {
        if (!prefs.sharperPages().get()) return image
        return try {
            sharper(context, image, prefs.sharperPagesDenoise().get()) ?: image
        } catch (e: Throwable) {
            // OutOfMemoryError and a missing native library included: the reader must still open the page.
            Log.w(TAG, "page left as it is", e)
            image
        }
    }

    private fun sharper(context: Context, image: Buffer, denoise: Boolean): Buffer? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(image.peek().inputStream(), null, bounds)
        if (!shouldUpscale(bounds.outWidth, bounds.outHeight)) return null
        // Animated pages would lose their animation.
        if (bounds.outMimeType == "image/gif") return null

        val dir = File(context.cacheDir, "sharper_pages")
        val file = File(dir, image.sha256().hex() + (if (denoise) "-d" else "") + ".jpg")
        if (file.length() > 0) {
            file.setLastModified(System.currentTimeMillis())
            return Buffer().apply { file.inputStream().use { readFrom(it) } }
        }

        val start = SystemClock.elapsedRealtime()
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val src = BitmapFactory.decodeStream(image.peek().inputStream(), null, options) ?: return null
        val out = try {
            val argb = if (src.config == Bitmap.Config.ARGB_8888) src else src.copy(Bitmap.Config.ARGB_8888, false)
            try {
                Upscaler.upscale(context, argb, denoise)
            } finally {
                if (argb !== src) argb.recycle()
            }
        } finally {
            src.recycle()
        } ?: return null

        val result = Buffer()
        out.compress(Bitmap.CompressFormat.JPEG, 95, result.outputStream())
        out.recycle()
        Log.i(TAG, "${bounds.outWidth}x${bounds.outHeight} gpu=${Upscaler.onGpu} ${SystemClock.elapsedRealtime() - start} ms")

        dir.mkdirs()
        val tmp = File(dir, file.name + ".tmp")
        tmp.outputStream().use { result.copyTo(it) }
        tmp.renameTo(file)
        trim(dir)
        return result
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

    private const val TAG = "KumahonUpscale"
}
