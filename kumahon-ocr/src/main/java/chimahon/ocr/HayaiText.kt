package chimahon.ocr

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

const val HAYAI_ENGINE = "hayai4"
val OLD_HAYAI_ENGINES = setOf("hayai", "hayai2", "hayai3")

private val dotRuns = Regex("\\.\\.\\.|・・・|･･･|．．．")

fun normaliseHayai(text: String): String = text.replace("\r", "").replace("\n", "").trim().replace(dotRuns, "…")

fun hayaiCropRect(block: OcrTextBlock, width: Int, height: Int): IntArray? {
    val bw = block.xmax - block.xmin
    val bh = block.ymax - block.ymin
    val padX = max(bw * 0.06, 4.0 / width)
    val padY = max(bh * 0.06, 4.0 / height)
    val left = floor((block.xmin - padX) * width).toInt().coerceIn(0, width - 1)
    val top = floor((block.ymin - padY) * height).toInt().coerceIn(0, height - 1)
    val right = ceil((block.xmax + padX) * width).toInt().coerceIn(left + 1, width)
    val bottom = ceil((block.ymax + padY) * height).toInt().coerceIn(top + 1, height)
    if (right - left < 4 || bottom - top < 4) return null
    return intArrayOf(left, top, right, bottom)
}

fun OcrTextBlock.withHayaiText(text: String): OcrTextBlock {
    val joined = normaliseHayai(text)
    val block = withoutCrossLines()
    val lines = block.lines
    if (joined.isEmpty() || lines.isEmpty()) return block
    val order = block.orderedLineIndices()
    val lens = order.joinToString("") { lines[it] }.codePoints().toArray()
    if (joined.codePointCount(0, joined.length) * 2 < lens.size) return block
    val hayai = withoutDoubledKanji(lens, joined.codePoints().toArray())
    if (lines.size == 1) return block.withHayaiLines(listOf(String(hayai, 0, hayai.size)))
    val (before, after) = alignLensToHayai(lens, hayai).let { it.before to it.after }
    val out = MutableList(lines.size) { "" }
    var lensEnd = 0
    var cursor = 0
    for ((k, i) in order.withIndex()) {
        lensEnd += lines[i].codePointCount(0, lines[i].length)
        val end = when {
            k == order.lastIndex -> hayai.size
            lines[i].isEmpty() -> before[lensEnd].coerceAtLeast(cursor)
            else -> after[lensEnd].coerceAtLeast(cursor)
        }
        out[i] = String(hayai, cursor, end - cursor)
        cursor = end
    }
    return block.withHayaiLines(out)
}

private fun OcrTextBlock.withHayaiLines(hayai: List<String>): OcrTextBlock =
    copy(lines = hayai, lensLines = (lensLines ?: lines).takeIf { it != hayai })

private class Alignment(val before: IntArray, val after: IntArray, val lensOf: IntArray)

private fun isKanji(codePoint: Int) = codePoint != '々'.code && Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN

private fun withoutDoubledKanji(lens: IntArray, hayai: IntArray): IntArray {
    if ((1 until hayai.size).none { hayai[it] == hayai[it - 1] && isKanji(hayai[it]) }) return hayai
    val lensOf = alignLensToHayai(lens, hayai).lensOf
    fun readOnce(j: Int) = lensOf[j] >= 0 && lens[lensOf[j]] == hayai[j]
    return hayai.indices.filterNot { j ->
        lensOf[j] < 0 && isKanji(hayai[j]) &&
            ((j > 0 && hayai[j - 1] == hayai[j] && readOnce(j - 1)) || (j < hayai.lastIndex && hayai[j + 1] == hayai[j] && readOnce(j + 1)))
    }.map { hayai[it] }.toIntArray()
}

private fun alignLensToHayai(lens: IntArray, hayai: IntArray): Alignment {
    val n = lens.size
    val m = hayai.size
    val cost = Array(n + 1) { IntArray(m + 1) }
    for (i in n downTo 0) {
        for (j in m downTo 0) {
            cost[i][j] = when {
                i == n -> m - j
                j == m -> n - i
                else -> minOf(
                    cost[i + 1][j + 1] + if (lens[i] == hayai[j]) 0 else 1,
                    cost[i + 1][j] + 1,
                    cost[i][j + 1] + 1,
                )
            }
        }
    }
    val before = IntArray(n + 1) { m }
    val after = IntArray(n + 1)
    val lensOf = IntArray(m) { -1 }
    var i = 0
    var j = 0
    while (i < n) {
        val diagonal = if (j < m) cost[i + 1][j + 1] + if (lens[i] == hayai[j]) 0 else 1 else Int.MAX_VALUE
        when (cost[i][j]) {
            diagonal -> { before[i] = j; lensOf[j] = i; i++; j++ }
            cost[i + 1][j] + 1 -> { before[i] = j; i++ }
            else -> j++
        }
        after[i] = j
    }
    return Alignment(before, after, lensOf)
}

private const val LONG_LINE = 13

private fun OcrTextBlock.byLine(): List<OcrTextBlock>? {
    val block = withoutCrossLines()
    val geometries = block.lineGeometries?.takeIf { it.size == block.lines.size && it.size >= 2 } ?: return null
    if (block.lines.maxOf { it.codePointCount(0, it.length) } < LONG_LINE) return null
    return block.orderedLineIndices().map { i ->
        val g = geometries[i]
        OcrTextBlock(g.xmin, g.ymin, g.xmax, g.ymax, listOf(block.lines[i]), block.vertical)
    }
}

fun hayaiUnits(blocks: List<OcrTextBlock>): List<OcrTextBlock> = blocks.flatMap { it.byLine() ?: listOf(it) }

fun withHayaiTexts(blocks: List<OcrTextBlock>, texts: List<String>): List<OcrTextBlock> {
    var next = 0
    return blocks.map { block ->
        val count = block.byLine()?.size ?: 1
        val text = (next until next + count).joinToString("") { normaliseHayai(texts.getOrElse(it) { "" }) }
        next += count
        block.withHayaiText(text)
    }
}

fun hayaiBoxesJson(blocks: List<OcrTextBlock>): String = buildJsonArray {
    blocks.forEach { b -> addJsonArray { add(b.xmin); add(b.ymin); add(b.xmax); add(b.ymax) } }
}.toString()

fun readWithHayaiOnPc(http: OkHttpClient, host: String, token: String, page: ByteArray, blocks: List<OcrTextBlock>): List<String> {
    val request = Request.Builder()
        .url("http://$host/hayai")
        .header("X-Boxes", hayaiBoxesJson(blocks))
        .header("X-Token", token)
        .post(page.toRequestBody())
        .build()
    http.newCall(request).execute().use { response ->
        val body = response.body.string()
        check(response.isSuccessful) { "the PC answered ${response.code} ${body.take(120)}" }
        val texts = Json.parseToJsonElement(body).jsonObject.getValue("texts").jsonArray.map { it.jsonPrimitive.content }
        check(texts.size == blocks.size) { "the PC read ${texts.size} boxes of ${blocks.size}" }
        return texts
    }
}
