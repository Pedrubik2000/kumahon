package kumahon.desktop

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

fun wheelKey(dy: Float): ReaderKey? = when {
    dy > 0f -> ReaderKey.Forward
    dy < 0f -> ReaderKey.Back
    else -> null
}

fun spreadStart(p: Int, view: Int) = if (view == 2 && p > 0 && p % 2 == 0) p - 1 else p

fun move(key: ReaderKey, p: Int, count: Int, view: Int): Int = when (key) {
    ReaderKey.Forward -> (if (view == 2 && p > 0) p + 2 else p + 1).let { if (it >= count) p else it }
    ReaderKey.Back -> if (view == 2) (if (p <= 1) 0 else p - 2) else maxOf(p - 1, 0)
    ReaderKey.First -> 0
    ReaderKey.Last -> spreadStart(maxOf(count - 1, 0), view)
    else -> p
}
