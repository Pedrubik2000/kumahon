package kumahon.upscale

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.util.Log

/**
 * 2x redraw of a page on ncnn: the GPU through Vulkan when the device has a real one, the CPU otherwise.
 * One page at a time; every call blocks until the page is done.
 */
object Upscaler {

    /**
     * A 2x ncnn model in the assets: its files without extension, its input and output blobs, the context a tile
     * needs on every side, and whether the net returns the tile alone or with that context.
     */
    data class Model(
        val asset: String,
        val input: String,
        val output: String,
        val pad: Int,
        val selfCrop: Boolean,
    )

    /** Real-CUGAN (bilibili/ailab, MIT): the best lines, heavy. */
    val CUGAN = Model("realcugan/up2x-no-denoise", "in0", "out0", 18, true)
    val CUGAN_DENOISE = Model("realcugan/up2x-denoise3x", "in0", "out0", 18, true)

    /** waifu2x upconv7 (nagadomi, MIT): about half the time of Real-CUGAN on a tablet GPU, softer lines. */
    val FAST = Model("waifu2x/scale2.0x_model", "Input1", "Eltwise4", 7, true)
    val FAST_DENOISE = Model("waifu2x/noise2_scale2.0x_model", "Input1", "Eltwise4", 7, true)

    init {
        System.loadLibrary("kumahon_upscale")
    }

    /** True when the last page ran on the GPU. */
    @Volatile
    var onGpu = false
        private set

    /**
     * [src] at twice its size, or null when the model or the page failed.
     * [src] must be an ARGB_8888 bitmap that is not a hardware bitmap.
     */
    @Synchronized
    fun upscale(context: Context, src: Bitmap, model: Model, seconds: Int = 45): Bitmap? {
        val loaded = nativeLoad(
            context.assets, model.asset.hashCode(), model.asset + ".param", model.asset + ".bin",
            model.input, model.output, model.pad, model.selfCrop,
        )
        if (loaded < 0) return null.also { Log.w("KumahonUpscale", "model ${model.asset} not loaded") }
        onGpu = loaded == 1
        val dst = Bitmap.createBitmap(src.width * 2, src.height * 2, Bitmap.Config.ARGB_8888)
        val code = nativeProcess(src, dst, seconds)
        if (code != 0) {
            Log.w("KumahonUpscale", "redraw failed with code $code")
            dst.recycle()
            return null
        }
        return dst
    }

    private external fun nativeLoad(
        assets: AssetManager,
        model: Int,
        param: String,
        bin: String,
        input: String,
        output: String,
        pad: Int,
        selfCrop: Boolean,
    ): Int

    private external fun nativeProcess(src: Bitmap, dst: Bitmap, seconds: Int): Int

    /** Whether pages are redrawn on a real GPU. Call it on the thread that calls [upscale]. */
    val hasGpu: Boolean by lazy { nativeHasGpu() }

    private external fun nativeHasGpu(): Boolean

    /** The redraw in progress starts no new tile for [ms] milliseconds (a page turn needs the GPU). Any thread. */
    fun rest(ms: Int) = nativeRest(ms)

    private external fun nativeRest(ms: Int)
}
