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
import kotlin.math.min

const val HAYAI_ENGINE = "hayai"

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
    val joined = text.replace("\r", "").replace("\n", "").trim()
    if (joined.isEmpty() || lines.isEmpty()) return this
    if (lines.size == 1) return copy(lines = listOf(joined))
    val flat = joined.codePoints().toArray()
    val weights = lines.map { it.length.coerceAtLeast(1) }
    val total = weights.sum()
    val n = flat.size
    val out = ArrayList<String>(lines.size)
    var cursor = 0
    var cumulative = 0
    for (i in lines.indices) {
        cumulative += weights[i]
        val linesAfter = lines.lastIndex - i
        val share = if (i == lines.lastIndex) n else Math.round(n.toDouble() * cumulative / total).toInt()
        val upper = if (n - cursor > linesAfter) n - linesAfter else min(cursor + 1, n)
        val end = share.coerceAtLeast(min(cursor + 1, n)).coerceAtMost(upper)
        out += String(flat, cursor, end - cursor)
        cursor = end
    }
    return copy(lines = out)
}

fun withHayaiTexts(blocks: List<OcrTextBlock>, texts: List<String>): List<OcrTextBlock> =
    blocks.mapIndexed { i, block -> block.withHayaiText(texts.getOrElse(i) { "" }) }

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
