package eu.kanade.tachiyomi.util

import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember

/**
 * Speed log lines, tag KumahonTiming (`adb logcat -s KumahonTiming`): one line per thing that should feel fast.
 * Lookups, ratings, mining and word colours log their own lines (same tag).
 */
object KumahonTiming {
    private const val TAG = "KumahonTiming"
    fun log(what: String, ms: Long) { Log.i(TAG, "$what: $ms ms") }
    fun since(what: String, t0: Long) = log(what, SystemClock.elapsedRealtime() - t0)

    /** App start → Home has its rows: once per process, from the process start. */
    @Volatile private var startLogged = false
    fun homeReady() {
        if (startLogged) return
        startLogged = true
        since("app start -> Home", Process.getStartElapsedRealtime())
    }

    // Reader: open → first page; page turn → page shown → its OCR boxes
    @Volatile private var openedAt = 0L
    @Volatile private var turnedAt = 0L
    @Volatile private var turnedTo = -1

    /** A step of opening a volume, from the reader's start (nothing once the first page is on screen). */
    fun readerStep(what: String) { openedAt.takeIf { it > 0 }?.let { since("volume open: $what", it) } }

    // the tap that opens a volume (ReaderActivity.newIntent): its time until the reader starts, and until the first page
    @Volatile private var tappedAt = 0L
    fun tapped() { tappedAt = SystemClock.elapsedRealtime() }

    fun readerOpened() {
        openedAt = SystemClock.elapsedRealtime(); turnedTo = -1; drawn.clear()
        if (tappedAt > 0 && openedAt - tappedAt < 10_000) log("tap -> reader starts", openedAt - tappedAt) else tappedAt = 0
    }
    // Lookup popup: the reader's last finger-up, then each step until the popup is full ("popup: <step> (after the tap): N ms")
    @Volatile private var touchUpAt = 0L
    fun touchUp() { touchUpAt = SystemClock.elapsedRealtime() }
    fun popupStep(what: String) { touchUpAt.takeIf { it > 0 && SystemClock.elapsedRealtime() - it < 15_000 }?.let { since("popup: $what (after the tap)", it) } }

    // pages whose image is already drawn in a live holder (preloaded): a turn to one shows it at once
    private val drawn = java.util.Collections.synchronizedSet(HashSet<Int>())
    fun pageGone(index: Int) { drawn.remove(index) }

    fun pageSelected(index: Int) {
        if (openedAt == 0L && index in drawn) { log("page turn -> page ${index + 1} shown (already drawn)", 0); turnedTo = -1; return }
        turnedAt = SystemClock.elapsedRealtime(); turnedTo = index
    }

    /** A page image is on screen; true when it is the page just opened or turned to (then its OCR is timed too). */
    fun pageShown(index: Int): Boolean {
        drawn.add(index)
        if (index != turnedTo) return false
        if (openedAt > 0) {
            since("volume open -> first page", openedAt); openedAt = 0
            if (tappedAt > 0) { since("TAP -> first page", tappedAt); tappedAt = 0 }
        }
        else since("page turn -> page ${index + 1} shown", turnedAt)
        turnedTo = -1
        return true
    }
}

/** Logs once how long this screen took from its first frame to [ready] (its data on screen). */
@Composable
fun TimeToReady(what: String, ready: Boolean) {
    val t0 = remember(what) { SystemClock.elapsedRealtime() }
    val done = remember(what) { booleanArrayOf(false) }
    LaunchedEffect(what, ready) {
        if (ready && !done[0]) { done[0] = true; KumahonTiming.since(what, t0) }
    }
}
