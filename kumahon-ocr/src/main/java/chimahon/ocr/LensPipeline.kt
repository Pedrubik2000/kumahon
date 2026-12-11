package chimahon.ocr

import kotlinx.coroutines.delay
import java.io.IOException
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class MergerType { LEGACY, OWOCR }

private const val MAX_RETRIES = 3
private const val RETRY_DELAY_MS = 1_000L

suspend fun <T> retryOcr(block: suspend () -> T): T {
    var lastError: Throwable? = null
    for (attempt in 1..MAX_RETRIES) {
        try {
            return block()
        } catch (error: Throwable) {
            lastError = error
            if (attempt == MAX_RETRIES) {
                break
            }
            delay(attempt * RETRY_DELAY_MS)
        }
    }
    throw IOException("OCR pipeline failed after $MAX_RETRIES attempts", lastError)
}

fun mergeRawChunks(
    rawChunks: List<RawChunk>,
    language: OcrLanguage,
    addSpaceOnMerge: Boolean? = null,
    merger: MergerType = MergerType.OWOCR,
): OcrDebugResult {
    val config = MergeConfig(
        language = language,
        addSpaceOnMerge = addSpaceOnMerge,
        imageWidth = rawChunks.firstOrNull()?.fullWidth?.toDouble(),
        imageHeight = rawChunks.firstOrNull()?.fullHeight?.toDouble(),
    )
    val mergedResults = when (merger) {
        MergerType.LEGACY -> rawChunks.flatMap { chunk ->
            LensMerger.autoMerge(chunk.lines, chunk.width, chunk.height, config).map { result ->
                result.normalizeFromChunk(chunk)
            }
        }
        MergerType.OWOCR -> {
            val allEngineLines = rawChunks.flatMap { chunk ->
                chunk.lines.map { it.toEngineLine(chunk, language) }
            }.distinctBy { it.text + it.bbox.toString() }
            OwOCRMerger.merge(allEngineLines, config)
        }
    }
    val dedupedResults = if (rawChunks.size > 1) dedupeChunkBoundaryResults(mergedResults) else mergedResults
    return OcrDebugResult(rawChunks = rawChunks, mergedResults = dedupedResults)
}

private fun OcrResult.normalizeFromChunk(chunk: RawChunk): OcrResult {
    val box = tightBoundingBox
    val globalPixelY = box.y + chunk.globalY.toDouble()
    val normalizedBBox = box.copy(
        x = box.x / chunk.fullWidth.toDouble(),
        y = globalPixelY / chunk.fullHeight.toDouble(),
        width = box.width / chunk.fullWidth.toDouble(),
        height = box.height / chunk.fullHeight.toDouble(),
    )

    val normalizedConstituents = constituentBoxes?.map { c ->
        val cgY = c.y + chunk.globalY.toDouble()
        c.copy(
            x = c.x / chunk.fullWidth.toDouble(),
            y = cgY / chunk.fullHeight.toDouble(),
            width = c.width / chunk.fullWidth.toDouble(),
            height = c.height / chunk.fullHeight.toDouble(),
        )
    }

    return copy(
        tightBoundingBox = normalizedBBox,
        constituentBoxes = normalizedConstituents,
    )
}

private fun OcrResult.toEngineLine(chunk: RawChunk, language: OcrLanguage): EngineLine {
    val box = tightBoundingBox
    val normBox = NormalizedBBox(
        left = box.x / chunk.fullWidth.toDouble(),
        top = (box.y + chunk.globalY.toDouble()) / chunk.fullHeight.toDouble(),
        right = (box.x + box.width) / chunk.fullWidth.toDouble(),
        bottom = (box.y + box.height + chunk.globalY.toDouble()) / chunk.fullHeight.toDouble(),
        rotation = Math.toRadians(box.rotation ?: 0.0),
    )
    val direction = when (forcedOrientation) {
        "vertical" -> WritingDirection.TTB
        else -> WritingDirection.LTR
    }
    return EngineLine(
        text = text,
        bbox = normBox,
        writingDirection = direction,
        language = language,
    )
}

fun dedupeChunkBoundaryResults(results: List<OcrResult>): List<OcrResult> {
    if (results.size < 2) return results

    val sorted = results.sortedBy { it.tightBoundingBox.y }
    val kept = mutableListOf<OcrResult>()

    for (candidate in sorted) {
        var isDuplicate = false
        for (i in kept.size - 1 downTo 0) {
            val existing = kept[i]

            if (candidate.tightBoundingBox.y - existing.tightBoundingBox.y > 0.005) break

            if (sameOrientation(existing, candidate) &&
                sameText(existing.text, candidate.text) &&
                (
                    iou(existing.tightBoundingBox, candidate.tightBoundingBox) >= 0.55 ||
                        closeCenters(existing.tightBoundingBox, candidate.tightBoundingBox)
                    )
            ) {
                isDuplicate = true
                break
            }
        }

        if (!isDuplicate) {
            kept.add(candidate)
        }
    }
    return kept
}

private fun sameText(a: String, b: String): Boolean = a.trim() == b.trim()

private fun sameOrientation(a: OcrResult, b: OcrResult): Boolean =
    (a.forcedOrientation ?: "") == (b.forcedOrientation ?: "")

private fun closeCenters(a: BoundingBox, b: BoundingBox): Boolean {
    val ax = a.x + a.width / 2.0
    val ay = a.y + a.height / 2.0
    val bx = b.x + b.width / 2.0
    val by = b.y + b.height / 2.0
    return hypot(ax - bx, ay - by) <= 0.01
}

private fun iou(a: BoundingBox, b: BoundingBox): Double {
    val ax2 = a.x + a.width
    val ay2 = a.y + a.height
    val bx2 = b.x + b.width
    val by2 = b.y + b.height

    val interW = max(0.0, min(ax2, bx2) - max(a.x, b.x))
    val interH = max(0.0, min(ay2, by2) - max(a.y, b.y))
    val interArea = interW * interH
    if (interArea <= 0.0) return 0.0

    val aArea = a.width * a.height
    val bArea = b.width * b.height
    val union = aArea + bArea - interArea
    return if (union <= 0.0) 0.0 else interArea / union
}
