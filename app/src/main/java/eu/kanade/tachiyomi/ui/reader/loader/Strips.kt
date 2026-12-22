package eu.kanade.tachiyomi.ui.reader.loader

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import eu.kanade.tachiyomi.util.lang.Hash
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.io.InputStream
import kotlin.math.roundToInt

internal object Strips {
    private const val MARK = "#strip="
    private const val PAGE_RATIO = 1200.0 / 822.0
    private const val KEEP_MS = 2 * 24 * 60 * 60 * 1000L

    fun count(width: Int, height: Int): Int =
        if (width <= 0 || height <= width * 3) 1 else (height / (width * PAGE_RATIO)).roundToInt().coerceAtLeast(2)

    fun url(image: String, index: Int, count: Int) = "$image$MARK$index/$count"

    fun image(url: String) = url.substringBefore(MARK)

    fun part(url: String): Pair<Int, Int>? {
        val part = url.substringAfter(MARK, "").split('/')
        val index = part.getOrNull(0)?.toIntOrNull() ?: return null
        val count = part.getOrNull(1)?.toIntOrNull() ?: return null
        return if (part.size == 2 && index in 0 until count) index to count else null
    }

    fun rows(height: Int, index: Int, count: Int): IntRange =
        (height.toLong() * index / count).toInt() until (height.toLong() * (index + 1) / count).toInt()

    fun count(file: File): Int {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        return count(bounds.outWidth, bounds.outHeight)
    }

    fun pages(open: () -> InputStream, save: (Int, Bitmap) -> Unit): Int {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        val count = count(bounds.outWidth, bounds.outHeight)
        if (count == 1) return 1
        @Suppress("DEPRECATION")
        val decoder = requireNotNull(open().use { BitmapRegionDecoder.newInstance(it, false) })
        try {
            repeat(count) { index ->
                val rows = rows(decoder.height, index, count)
                val bitmap = decoder.decodeRegion(Rect(0, rows.first, decoder.width, rows.last + 1), null)
                save(index, bitmap)
                bitmap.recycle()
            }
        } finally {
            decoder.recycle()
        }
        return count
    }

    @Synchronized
    fun slice(whole: File, url: String): File {
        val (index, count) = requireNotNull(part(url))
        val folder = File(Injekt.get<Application>().cacheDir, "chapter_strips").apply { mkdirs() }
        val target = File(folder, "${Hash.md5(image(url))}-$index-$count.jpg")
        if (target.length() > 0) return target
        val now = System.currentTimeMillis()
        folder.listFiles()?.filter { now - it.lastModified() > KEEP_MS }?.forEach { it.delete() }
        @Suppress("DEPRECATION")
        val decoder = requireNotNull(BitmapRegionDecoder.newInstance(whole.absolutePath, false))
        try {
            val rows = rows(decoder.height, index, count)
            val bitmap = decoder.decodeRegion(Rect(0, rows.first, decoder.width, rows.last + 1), null)
            val part = File(folder, "${target.name}.part")
            part.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            bitmap.recycle()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
        } finally {
            decoder.recycle()
        }
        return target
    }
}
