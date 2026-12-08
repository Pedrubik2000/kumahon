package eu.kanade.tachiyomi.ui.reader.eyes

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class GazeSample(val f: DoubleArray, val x: Double, val y: Double, val dot: Int)

class EyePoint(val page: Int, val x: Float, val y: Float, val t: Long)

class GazeModel(
    private val mean: DoubleArray,
    private val std: DoubleArray,
    private val wx: DoubleArray,
    private val wy: DoubleArray,
) {
    fun predict(f: DoubleArray): Pair<Double, Double> {
        var x = wx.last()
        var y = wy.last()
        for (i in mean.indices) {
            val z = (f[i] - mean[i]) / std[i]
            x += wx[i] * z
            y += wy[i] * z
        }
        return x to y
    }
}

object GazeFit {
    fun fit(samples: List<GazeSample>, lambda: Double = 1e-3): GazeModel? {
        val n = samples.size
        if (n < 12) return null
        val d = samples[0].f.size
        val mean = DoubleArray(d) { i -> samples.sumOf { it.f[i] } / n }
        val std = DoubleArray(d) { i -> sqrt(samples.sumOf { (it.f[i] - mean[i]).let { v -> v * v } } / n).takeIf { it > 1e-9 } ?: 1.0 }
        val mx = samples.sumOf { it.x } / n
        val my = samples.sumOf { it.y } / n
        val a = Array(d) { DoubleArray(d + 2) }
        for (s in samples) {
            val z = DoubleArray(d) { (s.f[it] - mean[it]) / std[it] }
            for (i in 0 until d) {
                for (j in 0 until d) a[i][j] += z[i] * z[j]
                a[i][d] += z[i] * (s.x - mx)
                a[i][d + 1] += z[i] * (s.y - my)
            }
        }
        for (i in 0 until d) a[i][i] += lambda * n
        for (c in 0 until d) {
            val p = (c until d).maxByOrNull { abs(a[it][c]) }!!
            if (abs(a[p][c]) < 1e-12) return null
            a[c] = a[p].also { a[p] = a[c] }
            for (r in 0 until d) {
                if (r == c) continue
                val k = a[r][c] / a[c][c]
                for (j in c until d + 2) a[r][j] -= k * a[c][j]
            }
        }
        val wx = DoubleArray(d + 1) { if (it < d) a[it][d] / a[it][it] else mx }
        val wy = DoubleArray(d + 1) { if (it < d) a[it][d + 1] / a[it][it] else my }
        return GazeModel(mean, std, wx, wy)
    }

    fun looError(samples: List<GazeSample>): Double? {
        var sum = 0.0
        var count = 0
        for (dot in samples.map { it.dot }.distinct()) {
            val model = fit(samples.filter { it.dot != dot }) ?: return null
            for (s in samples.filter { it.dot == dot }) {
                val (px, py) = model.predict(s.f)
                sum += hypot(px - s.x, py - s.y)
                count++
            }
        }
        return if (count == 0) null else sum / count
    }
}

fun parseEyePoints(lines: List<String>): List<EyePoint> = lines.mapNotNull { line ->
    val p = line.split(',')
    val page = p.getOrNull(0)?.toIntOrNull()
    val x = p.getOrNull(1)?.toIntOrNull()
    val y = p.getOrNull(2)?.toIntOrNull()
    val t = p.getOrNull(3)?.toLongOrNull()
    if (p.size != 4 || page == null || x == null || y == null || t == null) null else EyePoint(page, x / 1000f, y / 1000f, t)
}

object GazeSmooth {
    fun step(prev: Pair<Double, Double>?, raw: Pair<Double, Double>, dtMs: Long, tauMs: Double = 300.0): Pair<Double, Double> {
        if (prev == null || dtMs > 1000) return raw
        val a = 1 - exp(-dtMs / tauMs)
        return (prev.first + a * (raw.first - prev.first)) to (prev.second + a * (raw.second - prev.second))
    }
}

object EyeHeat {
    private val stops = listOf(
        0f to 0x303B82F6,
        0.45f to 0x9622D3EE.toInt(),
        0.7f to 0xB4FACC15.toInt(),
        1f to 0xD2EF4444.toInt(),
    )

    fun color(v: Float): Int {
        val x = v.coerceIn(0f, 1f)
        val i = stops.indexOfLast { it.first <= x }.coerceAtMost(stops.size - 2)
        val (a, ca) = stops[i]
        val (b, cb) = stops[i + 1]
        val k = (x - a) / (b - a)
        var out = 0
        for (shift in intArrayOf(24, 16, 8, 0)) {
            val p = (ca ushr shift) and 0xFF
            val q = (cb ushr shift) and 0xFF
            out = out or ((p + ((q - p) * k)).toInt().coerceIn(0, 255) shl shift)
        }
        return out
    }

    private const val MAX_GAP_MS = 250L
    private const val STEP_MS = 66L

    fun seconds(points: List<EyePoint>): Float {
        val sorted = points.sortedBy { it.t }
        var ms = if (sorted.isEmpty()) 0L else STEP_MS
        for (i in 1 until sorted.size) {
            val gap = sorted[i].t - sorted[i - 1].t
            ms += if (gap <= MAX_GAP_MS) gap else STEP_MS
        }
        return ms / 1000f
    }

    fun grid(points: List<EyePoint>, w: Int, h: Int, sigma: Float = 0.06f): FloatArray {
        val out = FloatArray(w * h)
        val s = sigma * w
        val reach = (s * 3).toInt() + 1
        for (p in points) {
            val cx = p.x * w
            val cy = p.y * h
            for (y in max(0, (cy - reach).toInt())..min(h - 1, (cy + reach).toInt())) {
                for (x in max(0, (cx - reach).toInt())..min(w - 1, (cx + reach).toInt())) {
                    val dx = x + 0.5f - cx
                    val dy = y + 0.5f - cy
                    out[y * w + x] += exp(-(dx * dx + dy * dy) / (2 * s * s))
                }
            }
        }
        val top = out.maxOrNull() ?: 0f
        if (top > 0f) for (i in out.indices) out[i] /= top
        return out
    }
}
