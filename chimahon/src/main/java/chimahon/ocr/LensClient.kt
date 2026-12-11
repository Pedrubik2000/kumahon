package chimahon.ocr

import android.graphics.Bitmap
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

class LensClient(
    httpClient: OkHttpClient = OkHttpClient(),
    apiKey: String = DEFAULT_API_KEY,
) {
    private val http = LensHttp(httpClient, apiKey, warn = { Log.w("KumahonOcr", it) }, info = { Log.i("KumahonOcr", it) })

    suspend fun processImageBytes(bytes: ByteArray, lang: String? = null): LensResult =
        withContext(Dispatchers.IO) {
            http.send(processImageFromBytes(bytes), lang)
        }

    suspend fun processImageBytes(bitmap: Bitmap, lang: String? = null): LensResult =
        withContext(Dispatchers.IO) {
            http.send(processImageInternal(bitmap), lang)
        }

    suspend fun getRawOcrData(
        bytes: ByteArray,
        language: OcrLanguage = OcrLanguage.JAPANESE,
    ): List<RawChunk> = withContext(Dispatchers.IO) {
        retryOcr {
            getRawOcrDataInternal(bytes, language)
        }
    }

    suspend fun getRawOcrData(
        bitmap: Bitmap,
        language: OcrLanguage = OcrLanguage.JAPANESE,
    ): List<RawChunk> = withContext(Dispatchers.IO) {
        retryOcr {
            getRawOcrDataInternal(bitmap, language)
        }
    }

    suspend fun getDebugOcrData(
        bytes: ByteArray,
        language: OcrLanguage = OcrLanguage.JAPANESE,
        addSpaceOnMerge: Boolean? = null,
        merger: MergerType = MergerType.OWOCR,
    ): OcrDebugResult = withContext(Dispatchers.IO) {
        retryOcr {
            mergeRawChunks(getRawOcrDataInternal(bytes, language), language, addSpaceOnMerge, merger)
        }
    }

    suspend fun getDebugOcrData(
        bitmap: Bitmap,
        language: OcrLanguage = OcrLanguage.JAPANESE,
        addSpaceOnMerge: Boolean? = null,
        merger: MergerType = MergerType.OWOCR,
    ): OcrDebugResult = withContext(Dispatchers.IO) {
        retryOcr {
            mergeRawChunks(getRawOcrDataInternal(bitmap, language), language, addSpaceOnMerge, merger)
        }
    }

    private fun getRawOcrDataInternal(bytes: ByteArray, language: OcrLanguage): List<RawChunk> =
        prepareForOcr(bytes).map { chunk ->
            try {
                rawChunk(chunk, language)
            } finally {
                chunk.bitmap.recycle()
            }
        }

    private fun getRawOcrDataInternal(bitmap: Bitmap, language: OcrLanguage): List<RawChunk> =
        prepareForOcr(bitmap).map { chunk ->
            try {
                rawChunk(chunk, language)
            } finally {
                if (chunk.bitmap !== bitmap) {
                    chunk.bitmap.recycle()
                }
            }
        }

    private fun rawChunk(chunk: ImageChunk, language: OcrLanguage): RawChunk =
        http.rawChunk(processImageInternal(chunk.bitmap), chunk.width, chunk.height, chunk.globalY, chunk.fullWidth, chunk.fullHeight, language)
}
