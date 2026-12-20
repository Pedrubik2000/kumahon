package kumahon.desktop

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.mutableStateMapOf
import chimahon.ocr.CHUNK_HEIGHT_LIMIT
import chimahon.ocr.HAYAI_ENGINE
import chimahon.ocr.CHUNK_OVERLAP_PX
import chimahon.ocr.IMAGE_MAX_DIMENSION
import chimahon.ocr.LensHttp
import chimahon.ocr.MAX_TOTAL_PIXELS
import chimahon.ocr.OcrFile
import chimahon.ocr.OcrFileData
import chimahon.ocr.OcrFileStorage
import chimahon.ocr.OcrLanguage
import chimahon.ocr.OcrPageData
import chimahon.ocr.OcrTextBlock
import chimahon.ocr.PageRecognizer
import chimahon.ocr.ProcessedImage
import chimahon.ocr.TALL_IMAGE_CHUNK_THRESHOLD
import chimahon.ocr.WEBTOON_ASPECT_RATIO
import chimahon.ocr.mergeRawChunks
import chimahon.ocr.pageBlocks
import chimahon.ocr.hayaiUnits
import chimahon.ocr.withHayaiTexts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.min
import kotlin.math.sqrt

class OcrChunk(val image: ProcessedImage, val width: Int, val height: Int, val globalY: Int, val fullWidth: Int, val fullHeight: Int)

private val ocrJson = Json { ignoreUnknownKeys = true; explicitNulls = false }

fun ocrFileOf(volume: File): File? = when {
    volume.isDirectory -> File(volume, ".ocr_cache.json")
    else -> File(volume.parentFile, "${volume.name}.ocr.json")
}

class FileOcrStorage(private val file: File) : OcrFileStorage {
    override fun read(): String? = if (file.isFile) file.readText() else null

    override fun write(text: String): Boolean {
        var tmp: File? = null
        return try {
            file.parentFile?.mkdirs()
            tmp = File.createTempFile(file.name, ".tmp", file.parentFile)
            tmp.writeText(text)
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            true
        } catch (e: Exception) {
            tmp?.delete()
            System.err.println("ocr: cannot write ${file.name}: $e")
            false
        }
    }

    override fun delete() {
        file.delete()
    }
}

fun ocrChunks(bytes: ByteArray): List<OcrChunk> {
    val img = Image.makeFromEncoded(bytes)
    val w = img.width
    val h = img.height
    val tall = h > TALL_IMAGE_CHUNK_THRESHOLD || (h.toDouble() / w > WEBTOON_ASPECT_RATIO && w.toLong() * h > MAX_TOTAL_PIXELS)
    return try {
        if (tall) {
            val step = (CHUNK_HEIGHT_LIMIT - CHUNK_OVERLAP_PX).coerceAtLeast(1)
            generateSequence(0) { it + step }.takeWhile { it < h }.map { y ->
                val ch = min(CHUNK_HEIGHT_LIMIT, h - y)
                OcrChunk(encode(img, y, ch, w, ch), w, ch, y, w, h)
            }.toList()
        } else {
            val (fw, fh) = if (w.toLong() * h <= MAX_TOTAL_PIXELS) w to h else {
                val ar = w.toDouble() / h
                val nw = sqrt(MAX_TOTAL_PIXELS * ar).toInt().coerceAtLeast(1)
                nw to (nw / ar).toInt().coerceAtLeast(1)
            }
            listOf(OcrChunk(encode(img, 0, h, fw, fh), fw, fh, 0, fw, fh))
        }
    } finally {
        img.close()
    }
}

private fun encode(img: Image, y: Int, h: Int, boxW: Int, boxH: Int): ProcessedImage {
    val scale = min(1f, min(IMAGE_MAX_DIMENSION.toFloat() / boxW, IMAGE_MAX_DIMENSION.toFloat() / boxH))
    val ow = (boxW * scale).toInt().coerceAtLeast(1)
    val oh = (boxH * scale).toInt().coerceAtLeast(1)
    val surface = Surface.makeRasterN32Premul(ow, oh)
    try {
        surface.canvas.clear(0xFFFFFFFF.toInt())
        surface.canvas.drawImageRect(img, Rect.makeXYWH(0f, y.toFloat(), img.width.toFloat(), h.toFloat()), Rect.makeWH(ow.toFloat(), oh.toFloat()), FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true)
        val jpeg = surface.makeImageSnapshot().use { it.encodeToData(EncodedImageFormat.JPEG, 90)!!.bytes }
        return ProcessedImage(jpeg, ow, oh)
    } finally {
        surface.close()
    }
}

suspend fun lensBlocks(http: LensHttp, bytes: ByteArray, language: OcrLanguage = OcrLanguage.JAPANESE): List<OcrTextBlock> =
    PageRecognizer { b, lang ->
        withContext(Dispatchers.IO) {
            val raw = ocrChunks(b).map { http.rawChunk(it.image, it.width, it.height, it.globalY, it.fullWidth, it.fullHeight, lang) }
            mergeRawChunks(raw, lang).mergedResults
        }
    }.pageBlocks(bytes, language)

class PageOcr(
    storage: OcrFileStorage?,
    private val read: (Int) -> ByteArray,
    private val recognize: suspend (ByteArray) -> List<OcrTextBlock>,
    private val scope: CoroutineScope,
    private val language: String = OcrLanguage.JAPANESE.bcp47,
    private val reread: (suspend (ByteArray, List<OcrTextBlock>) -> List<String>)? = null,
    private val rereadOn: () -> Boolean = { true },
) {
    private val file = storage?.let { OcrFile(it, ocrJson) }
    private val inflight = ConcurrentHashMap<Int, Deferred<Result<Unit>>>()
    private var loaded = false
    private val engines = ConcurrentHashMap<Int, String>()
    private val tried = ConcurrentHashMap.newKeySet<Int>()
    private val rereadLock = Mutex()
    val blocks: SnapshotStateMap<Int, List<OcrTextBlock>> = mutableStateMapOf()
    val failed = mutableStateOf<String?>(null)
    val rereadFailing = mutableStateOf(false)
    val readingAgain = mutableStateOf(false)

    suspend fun load() {
        if (loaded) return
        val data = withContext(Dispatchers.IO) { file?.load() }
        data?.pages?.forEach { (i, p) ->
            blocks.putIfAbsent(i, p.blocks)
            engines[i] = p.engine
        }
        loaded = true
    }

    suspend fun fill(pages: List<Int>) {
        load()
        for (p in pages) {
            if (p in blocks) continue
            val job = inflight.getOrPut(p) {
                scope.async(Dispatchers.IO) {
                    try {
                        runCatching {
                            val found = recognize(read(p))
                            saveLock.withLock {
                                file?.savePage(p, OcrPageData(found, language))
                                blocks[p] = found
                            }
                        }
                    } finally {
                        inflight.remove(p)
                    }
                }
            }
            try {
                job.await().getOrThrow()
                failed.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                inflight.remove(p)
                failed.value = e.message ?: e.toString()
                return
            }
        }
        improve(pages)
    }

    suspend fun readAgain(pages: List<Int>) {
        if (readingAgain.value) return
        readingAgain.value = true
        try {
            load()
            withContext(Dispatchers.IO) {
                for (p in pages) {
                    val found = recognize(read(p))
                    saveLock.withLock {
                        file?.savePage(p, OcrPageData(found, language))
                        blocks[p] = found
                        engines.remove(p)
                    }
                    tried.remove(p)
                }
            }
            failed.value = null
            improve(pages)?.join()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed.value = e.message ?: e.toString()
        } finally {
            readingAgain.value = false
        }
    }

    private fun improve(pages: List<Int>): Job? {
        val reread = reread?.takeIf { rereadOn() } ?: return null
        if (language.isNotEmpty() && !language.startsWith("ja")) return null
        val todo = pages.filter { engines[it] != HAYAI_ENGINE && !blocks[it].isNullOrEmpty() && tried.add(it) }
        if (todo.isEmpty()) return null
        return scope.launch(Dispatchers.IO) {
            rereadLock.withLock {
                for (p in todo) {
                    val lens = blocks[p] ?: continue
                    val texts = try {
                        reread(read(p), hayaiUnits(lens))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        System.err.println("hayai: page $p: $e")
                        todo.filter { it >= p }.forEach { tried.remove(it) }
                        rereadFailing.value = true
                        break
                    }
                    rereadFailing.value = false
                    val better = withHayaiTexts(lens, texts)
                    saveLock.withLock {
                        file?.savePage(p, OcrPageData(better, language, engine = HAYAI_ENGINE))
                        blocks[p] = better
                        engines[p] = HAYAI_ENGINE
                    }
                }
            }
        }
    }

    companion object {
        private val saveLock = Mutex()
    }
}
