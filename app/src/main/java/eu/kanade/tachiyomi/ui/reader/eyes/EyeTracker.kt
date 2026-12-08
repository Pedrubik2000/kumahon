package eu.kanade.tachiyomi.ui.reader.eyes

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.ImageProcessingOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class EyeHit(val mangaId: Long, val chapterId: Long, val page: Int, val x: Float, val y: Float)

class EyeStore(context: Context) {
    private val dir = File(context.filesDir, "eyes").apply { mkdirs() }
    private val buffer = HashMap<String, StringBuilder>()
    private var pending = 0

    private fun key(manga: Long, chapter: Long) = "$manga-$chapter"

    @Synchronized
    fun add(hit: EyeHit, t: Long) {
        buffer.getOrPut(key(hit.mangaId, hit.chapterId)) { StringBuilder() }
            .append(hit.page).append(',').append((hit.x * 1000).toInt()).append(',').append((hit.y * 1000).toInt()).append(',').append(t).append('\n')
        if (++pending >= 60) flush()
    }

    @Synchronized
    fun flush() {
        buffer.forEach { (k, text) -> File(dir, "$k.csv").appendText(text.toString()) }
        buffer.clear()
        pending = 0
    }

    @Synchronized
    fun read(manga: Long, chapter: Long): List<EyePoint> {
        flush()
        val file = File(dir, "${key(manga, chapter)}.csv")
        if (!file.exists()) return emptyList()
        return parseEyePoints(file.readLines())
    }

    @Synchronized
    fun delete(manga: Long, chapter: Long) {
        buffer.remove(key(manga, chapter))
        File(dir, "${key(manga, chapter)}.csv").delete()
    }
}

class EyeTracker(private val owner: ComponentActivity) {
    val store = EyeStore(owner)
    val faceSeen = MutableStateFlow(false)
    val point = MutableStateFlow<Pair<Float, Float>?>(null)
    private var smooth: Pair<Double, Double>? = null
    private var smoothAt = 0L

    @Volatile var collector: ((DoubleArray) -> Unit)? = null
    @Volatile var model: GazeModel? = null
    @Volatile var mapper: ((Float, Float) -> EyeHit?)? = null
    @Volatile var onError: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var landmarker: FaceLandmarker? = null
    private var provider: ProcessCameraProvider? = null
    private var last = 0L
    private val sizeLogged = AtomicBoolean(false)
    @Volatile private var aw = 1f
    @Volatile private var ah = 1f

    private fun fail() {
        main.post { onError?.invoke() }
    }

    fun start(): Boolean {
        if (landmarker != null) return true
        landmarker = runCatching {
            FaceLandmarker.createFromOptions(
                owner,
                FaceLandmarker.FaceLandmarkerOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build())
                    .setRunningMode(RunningMode.LIVE_STREAM)
                    .setNumFaces(1)
                    .setResultListener { result, _ ->
                        val f = result.faceLandmarks().firstOrNull()?.takeIf { it.size >= 478 }?.let { lm ->
                            features(aw, ah) { i -> lm[i].x() to lm[i].y() }
                        }
                        faceSeen.value = f != null
                        if (f == null) point.value = null
                        if (f != null) onFeatures(f)
                    }
                    .setErrorListener {
                        Log.e("EyeTracker", "mediapipe", it)
                        fail()
                    }
                    .build(),
            )
        }.onFailure { Log.e("EyeTracker", "start", it) }.getOrNull() ?: return false
        val future = ProcessCameraProvider.getInstance(owner)
        future.addListener(
            {
                if (landmarker == null) return@addListener
                runCatching {
                    val cameras = future.get()
                    provider = cameras
                    val analysis = analysis()
                    cameras.unbindAll()
                    cameras.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
                }.onFailure {
                    Log.e("EyeTracker", "camera", it)
                    fail()
                }
            },
            ContextCompat.getMainExecutor(owner),
        )
        return true
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun analysis(): ImageAnalysis {
        val builder = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                    .build(),
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
        fpsRange()?.let { Camera2Interop.Extender(builder).setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
        return builder.build().also { analysis ->
            analysis.setAnalyzer(executor) { proxy ->
                val now = SystemClock.uptimeMillis()
                val mp = landmarker
                if (mp == null || now - last < 50) {
                    proxy.close()
                } else {
                    last = now
                    val turned = proxy.imageInfo.rotationDegrees
                    if (last == now && sizeLogged.compareAndSet(false, true)) Log.i("EyeTracker", "frames ${proxy.width}x${proxy.height}")
                    aw = (if (turned % 180 == 0) proxy.width else proxy.height).toFloat()
                    ah = (if (turned % 180 == 0) proxy.height else proxy.width).toFloat()
                    val bitmap = proxy.toBitmap()
                    proxy.close()
                    mp.detectAsync(BitmapImageBuilder(bitmap).build(), ImageProcessingOptions.builder().setRotationDegrees(turned).build(), now)
                }
            }
        }
    }

    private fun fpsRange(): Range<Int>? {
        val manager = owner.getSystemService(CameraManager::class.java)
        val id = manager.cameraIdList.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT }
            ?: return null
        return manager.getCameraCharacteristics(id).get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?.minWithOrNull(compareBy({ abs(it.upper - 15) }, { it.upper - it.lower }))
    }

    fun stop() {
        point.value = null
        smooth = null
        provider?.unbindAll()
        provider = null
        val mp = landmarker
        landmarker = null
        if (mp != null) executor.execute { mp.close() }
        faceSeen.value = false
        store.flush()
    }

    fun close() {
        stop()
        executor.shutdown()
    }

    private fun onFeatures(f: DoubleArray) {
        collector?.let { it(f); return }
        val raw = model?.predict(f) ?: return
        val now = SystemClock.uptimeMillis()
        val gaze = GazeSmooth.step(smooth, raw, now - smoothAt)
        smooth = gaze
        smoothAt = now
        point.value = gaze.first.toFloat() to gaze.second.toFloat()
        val t = System.currentTimeMillis()
        main.post {
            val hit = mapper?.invoke(gaze.first.toFloat(), gaze.second.toFloat())
            hit?.let { store.add(it, t) }
            spread(gaze, hit != null)
        }
    }

    private val box = doubleArrayOf(Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE)
    private var seenCount = 0
    private var hitCount = 0

    private fun spread(g: Pair<Double, Double>, hit: Boolean) {
        box[0] = min(box[0], g.first)
        box[1] = max(box[1], g.first)
        box[2] = min(box[2], g.second)
        box[3] = max(box[3], g.second)
        seenCount++
        if (hit) hitCount++
        if (seenCount < 150) return
        Log.i("EyeTracker", "gaze x ${box[0].toInt()}..${box[1].toInt()} y ${box[2].toInt()}..${box[3].toInt()} on page $hitCount/$seenCount")
        box[0] = Double.MAX_VALUE
        box[1] = -Double.MAX_VALUE
        box[2] = Double.MAX_VALUE
        box[3] = -Double.MAX_VALUE
        seenCount = 0
        hitCount = 0
    }

    companion object {
        fun features(aw: Float, ah: Float, at: (Int) -> Pair<Float, Float>): DoubleArray {
            fun px(i: Int) = at(i).let { (it.first * aw).toDouble() to (it.second * ah).toDouble() }

            fun eye(iris: Int, a: Int, b: Int): List<Double> {
                val (ax, ay) = px(a)
                val (bx, by) = px(b)
                val (ix, iy) = px(iris)
                val ex = bx - ax
                val ey = by - ay
                val len2 = ex * ex + ey * ey
                val dx = ix - (ax + bx) / 2
                val dy = iy - (ay + by) / 2
                return listOf((dx * ex + dy * ey) / len2, (-dx * ey + dy * ex) / len2)
            }

            val (lx, ly) = px(33)
            val (rx, ry) = px(263)
            val (nx, ny) = px(1)
            val mx = (lx + rx) / 2
            val my = (ly + ry) / 2
            val span = hypot(rx - lx, ry - ly)
            val l = eye(468, 33, 133)
            val r = eye(473, 362, 263)
            val u = (l[0] + r[0]) / 2
            val v = (l[1] + r[1]) / 2
            return (l + r + listOf((nx - mx) / span, (ny - my) / span, u * u, v * v, u * v)).toDoubleArray()
        }
    }
}
