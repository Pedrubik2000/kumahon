package eu.kanade.tachiyomi.data.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.os.SystemClock
import chimahon.local.ocr.HayaiOcrEngine
import chimahon.ocr.OcrTextBlock
import chimahon.ocr.hayaiCropRect
import chimahon.ocr.readWithHayaiOnPc
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import logcat.LogPriority
import okhttp3.OkHttpClient
import okhttp3.Request
import tachiyomi.core.common.util.system.logcat
import java.io.File
import java.util.concurrent.TimeUnit

class HayaiText(
    context: Context,
    private val http: OkHttpClient,
    private val prefs: ReaderPreferences,
) {
    sealed interface Model {
        data object Missing : Model
        data class Downloading(val done: Long, val total: Long) : Model
        data class Failed(val reason: String) : Model
        data object Ready : Model
    }

    enum class PageState { WAITING, PC, TABLET, DONE }

    val page = MutableStateFlow(PageState.WAITING)
    val readingAgain = MutableStateFlow(false)
    val readAgain = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, HayaiOcrEngine.MODEL_DIR)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _model = MutableStateFlow(if (modelOnDisk()) Model.Ready else Model.Missing)
    val model: StateFlow<Model> = _model.asStateFlow()

    private val engine by lazy { HayaiOcrEngine(appContext) }
    private var pcQuietUntil = 0L

    private val pcClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.MINUTES)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private fun modelOnDisk() = HayaiOcrEngine.hasRequiredFiles(dir)

    private fun pc(): String = prefs.sharperPagesPc().get().trim().substringAfter("://").trimEnd('/')

    fun pcSet(): Boolean = pc().isNotEmpty()

    fun canRead(here: Boolean): Boolean =
        (pcSet() && SystemClock.elapsedRealtime() >= pcQuietUntil) || (here && modelOnDisk())

    suspend fun read(page: ByteArray, blocks: List<OcrTextBlock>, here: Boolean): Pair<String, List<String>>? {
        if (blocks.isEmpty()) return null
        if (pcSet() && SystemClock.elapsedRealtime() >= pcQuietUntil) {
            try {
                return "pc" to readWithHayaiOnPc(pcClient, pc(), prefs.sharperPagesPcToken().get().trim(), page, blocks)
            } catch (e: Exception) {
                pcQuietUntil = SystemClock.elapsedRealtime() + PC_QUIET_MS
                logcat(LogPriority.WARN) { "Hayai: the PC did not read the page: ${e.message}" }
            }
        }
        if (!here || !modelOnDisk()) return null
        return readHere(page, blocks)?.let { "tablet" to it }
    }

    private suspend fun readHere(page: ByteArray, blocks: List<OcrTextBlock>): List<String>? {
        val bitmap = try {
            BitmapFactory.decodeByteArray(page, 0, page.size, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 })
        } catch (e: OutOfMemoryError) {
            null
        } ?: return null
        try {
            return blocks.map { block ->
                currentCoroutineContext().ensureActive()
                val r = hayaiCropRect(block, bitmap.width, bitmap.height) ?: return@map ""
                val crop = Bitmap.createBitmap(bitmap, r[0], r[1], r[2] - r[0], r[3] - r[1])
                try {
                    engine.recognizeCrop(crop)
                } finally {
                    if (crop !== bitmap) crop.recycle()
                }
            }
        } finally {
            bitmap.recycle()
        }
    }

    fun onUnmeteredNetwork(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.activeNetwork != null && !cm.isActiveNetworkMetered
    }

    fun download() {
        if (_model.value is Model.Downloading || modelOnDisk()) return
        _model.value = Model.Downloading(0, MODEL_BYTES)
        scope.launch {
            _model.value = try {
                dir.mkdirs()
                var done = 0L
                for (name in FILES) {
                    val target = File(dir, name)
                    if (target.isFile && target.length() > 0) {
                        done += target.length()
                        continue
                    }
                    val part = File(dir, "$name.part")
                    http.newCall(Request.Builder().url("$BASE/$name").build()).execute().use { response ->
                        check(response.isSuccessful) { "HTTP ${response.code}" }
                        response.body.byteStream().use { input ->
                            part.outputStream().use { out ->
                                val buf = ByteArray(1 shl 16)
                                var last = 0L
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    done += n
                                    if (done - last > 2_000_000) {
                                        last = done
                                        _model.value = Model.Downloading(done, MODEL_BYTES)
                                    }
                                }
                            }
                        }
                    }
                    check(part.renameTo(target)) { "could not save $name" }
                }
                if (modelOnDisk()) Model.Ready else Model.Failed("files missing")
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "Hayai: model download failed" }
                Model.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun deleteModel() {
        engine.close()
        dir.deleteRecursively()
        _model.value = Model.Missing
    }

    companion object {
        const val MODEL_BYTES = 269_625_608L
        private const val PC_QUIET_MS = 60_000L
        private const val BASE = "https://huggingface.co/JustANormalTinkerer/hayai-ocr-v2.7-supernova-onnx/resolve/main"
        private val FILES = listOf(
            HayaiOcrEngine.CONFIG_FILE,
            HayaiOcrEngine.TOKENIZER_FILE,
            HayaiOcrEngine.POS_EMBED_FILE,
            HayaiOcrEngine.PREFILL_INT8,
            HayaiOcrEngine.DECODE_INT8,
        )
    }
}
