package kumahon.upscale

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/** The real models on a drawn page: odd sizes, several tiles. `ANDROID_SERIAL=<device> gradlew :kumahon-upscale:connectedDebugAndroidTest` */
@RunWith(AndroidJUnit4::class)
class UpscalerTest {

    @Test
    fun twiceTheSizeAndStillTheSamePicture() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Log.i("KumahonUpscale", "test hasGpu=${Upscaler.hasGpu}")
        // 3 x 3 tiles, the last ones odd-sized.
        val src = Bitmap.createBitmap(431, 517, Bitmap.Config.ARGB_8888)
        Canvas(src).apply {
            drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = Color.rgb(160, 190, 150)
            drawRect(0f, 300f, 431f, 517f, paint)
            paint.color = Color.rgb(200, 60, 40)
            drawCircle(330f, 120f, 70f, paint)
            paint.color = Color.BLACK
            paint.textSize = 34f
            for (i in 0 until 12) drawText("あんなにたくさん $i", 12f, 40f + i * 40f, paint)
        }
        val models = listOf(
            Upscaler.CUGAN, Upscaler.CUGAN_DENOISE, Upscaler.FAST, Upscaler.FAST_DENOISE,
        )
        for (model in models) {
            val denoise = model.asset
            val start = SystemClock.elapsedRealtime()
            val out = Upscaler.upscale(context, src, model)
            Log.i("KumahonUpscale", "test denoise=$denoise gpu=${Upscaler.onGpu} ${SystemClock.elapsedRealtime() - start} ms")
            assertNotNull(out)
            out!!
            assertEquals(src.width * 2, out.width)
            assertEquals(src.height * 2, out.height)

            // Shrunk back, it must be the picture we gave: a swapped channel, a shifted or a black tile all fail this.
            val back = Bitmap.createScaledBitmap(out, src.width, src.height, true)
            var sum = 0L
            var worstTile = 0L
            for (ty in 0 until 3) for (tx in 0 until 3) {
                var tile = 0L
                var n = 0
                for (y in ty * 172 until minOf((ty + 1) * 172, src.height) step 3) {
                    for (x in tx * 144 until minOf((tx + 1) * 144, src.width) step 3) {
                        val a = src.getPixel(x, y)
                        val b = back.getPixel(x, y)
                        tile += abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))
                        n += 3
                    }
                }
                sum += tile / n
                worstTile = maxOf(worstTile, tile / n)
            }
            Log.i("KumahonUpscale", "test denoise=$denoise mean difference ${sum / 9}, worst part $worstTile (of 255)")
            assertTrue("part of the picture differs by $worstTile of 255", worstTile < 20)
        }
    }

    /** How long a page of the usual black-and-white scan size takes (read the log; nothing is asserted on time). */
    @Test
    fun aScanSizedPage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val src = Bitmap.createBitmap(1125, 1600, Bitmap.Config.ARGB_8888)
        Canvas(src).apply {
            drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 30f }
            for (i in 0 until 50) drawText("とはいえあたしバイトやったことねーからさー $i", 20f, 40f + i * 31f, paint)
        }
        for (model in listOf(Upscaler.CUGAN_DENOISE, Upscaler.CUGAN_DENOISE, Upscaler.FAST_DENOISE)) {
            val start = SystemClock.elapsedRealtime()
            val out = Upscaler.upscale(context, src, model)
            Log.i("KumahonUpscale", "test 1125x1600 ${model.asset} gpu=${Upscaler.onGpu} ${SystemClock.elapsedRealtime() - start} ms, done=${out != null}")
            out?.recycle()
        }
    }
}
