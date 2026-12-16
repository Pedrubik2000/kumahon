package kumahon.desktop

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key

enum class ReaderKey { Forward, Back, First, Last, Exit, Fullscreen }

fun readerKey(key: Key): ReaderKey? = when (key) {
    Key.DirectionLeft, Key.PageDown -> ReaderKey.Forward
    Key.DirectionRight, Key.PageUp -> ReaderKey.Back
    Key.MoveHome -> ReaderKey.First
    Key.MoveEnd -> ReaderKey.Last
    Key.Escape -> ReaderKey.Exit
    Key.F11 -> ReaderKey.Fullscreen
    else -> null
}

fun tapKey(x: Float, width: Float): ReaderKey? = when {
    x < width * 0.33f -> ReaderKey.Forward
    x > width * 0.67f -> ReaderKey.Back
    else -> null
}

class WheelGate(private val gapMs: Long = 250) {
    private var acc = 0f
    private var fired = -1_000_000L
    private var seen = -1_000_000L

    fun feed(dy: Float, nowMs: Long): ReaderKey? {
        if (nowMs - seen > 300) acc = 0f
        seen = nowMs
        if (nowMs - fired < gapMs) return null
        acc += dy
        if (kotlin.math.abs(acc) < 1f) return null
        val key = if (acc > 0f) ReaderKey.Forward else ReaderKey.Back
        acc = 0f
        fired = nowMs
        return key
    }
}

fun spreadStart(p: Int, view: Int) = if (view == 2 && p > 0 && p % 2 == 0) p - 1 else p

fun move(key: ReaderKey, p: Int, count: Int, view: Int): Int = when (key) {
    ReaderKey.Forward -> (if (view == 2 && p > 0) p + 2 else p + 1).let { if (it >= count) p else it }
    ReaderKey.Back -> if (view == 2) (if (p <= 1) 0 else p - 2) else maxOf(p - 1, 0)
    ReaderKey.First -> 0
    ReaderKey.Last -> spreadStart(maxOf(count - 1, 0), view)
    else -> p
}

fun finished(page: Int, view: Int, count: Int) = page + (if (view == 2 && page > 0) 1 else 0) >= count - 1

const val SCROLL = 3

fun scrollPageSize(box: Size, image: Size?, fitWidth: Boolean): Size {
    if (image == null || image.width <= 0f || image.height <= 0f || box.width <= 0f) return Size(box.width, box.height)
    val k = if (fitWidth || box.height <= 0f) box.width / image.width else minOf(box.width / image.width, box.height / image.height)
    return Size(image.width * k, image.height * k)
}

fun pageAt(items: List<Triple<Int, Int, Int>>, y: Int): Int? =
    items.firstOrNull { (_, top, size) -> y >= top && y < top + size }?.first
        ?: items.lastOrNull { (_, top, _) -> top <= y }?.first
        ?: items.firstOrNull()?.first
