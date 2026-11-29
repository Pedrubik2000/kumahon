package kumahon.upscale

import android.content.Context
import android.graphics.Bitmap

/**
 * Real-CUGAN 2x (models from bilibili/ailab, MIT) on ncnn: the GPU through Vulkan when the device has it,
 * the CPU otherwise. One page at a time; every call blocks until the page is done.
 */
object Upscaler {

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
    fun upscale(context: Context, src: Bitmap, denoise: Boolean): Bitmap? {
        val name = if (denoise) "up2x-denoise3x" else "up2x-no-denoise"
        val loaded = nativeLoad(context.assets, if (denoise) 1 else 0, "realcugan/$name.param", "realcugan/$name.bin")
        if (loaded < 0) return null
        onGpu = loaded == 1
        val dst = Bitmap.createBitmap(src.width * 2, src.height * 2, Bitmap.Config.ARGB_8888)
        if (nativeProcess(src, dst) != 0) {
            dst.recycle()
            return null
        }
        return dst
    }

    private external fun nativeLoad(assets: android.content.res.AssetManager, model: Int, param: String, bin: String): Int

    private external fun nativeProcess(src: Bitmap, dst: Bitmap): Int
}
