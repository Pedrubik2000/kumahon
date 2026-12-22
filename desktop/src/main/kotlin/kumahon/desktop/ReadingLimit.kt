package kumahon.desktop

import androidx.compose.runtime.*
import chimahon.anilist.Boundary
import chimahon.anilist.Edition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun Pages.proof(n: Int): String? {
    if (!unchanged()) return null
    if (damaged != null && (damaged.substringAfter("damaged page ", "").toIntOrNull() ?: 0) <= n) return null
    if (names.take(n).any { name -> names.count { it == name } != 1 }) return null
    return runCatching { Edition.prefix(n, count, ::bytes) }.getOrNull()
}

internal fun Pages.localAnchor(n: Int): String? {
    val file = source?.takeIf { it.isFile && unchanged() } ?: return null
    val order = names.take(n).joinToString("\u0000")
    return Edition.local(file.canonicalPath, order, file::inputStream)
}

internal fun Pages.allowedCount(v: Int?, store: chimahon.anilist.ReadingStore, active: List<chimahon.anilist.ReadingPause>): Int {
    if (!unchanged()) return 0
    val limits = active.map { pause ->
        val b = pause.limit
        val proof = if (v == b.volume && b.prefix != null) proof(b.page) else null
        val original = v == b.volume && b.chapter == null && b.prefix == null && store.hasAnchor(pause) && store.original(pause, localAnchor(b.page))
        when {
            !b.allowsVolume(v, 1, proof, original) -> 0
            v == b.volume -> b.page
            else -> count
        }
    }
    return if (unchanged()) minOf(count, limits.minOrNull() ?: count) else 0
}

@Composable
internal fun readingLimit(link: PaceLink?, pages: Pages): Int {
    if (link == null) return pages.count
    val engine = link.pace.engine
    val loaded by produceState(engine.loaded.isCompleted, engine) { engine.loaded.await(); value = true }
    if (!loaded) return -1
    val all by engine.all.collectAsState()
    val now by engine.now.collectAsState()
    val s = all[link.mediaId]
    val active = s?.pauses.orEmpty().filter { it.until > now }
    val v = link.volume
    val legacy = if (s != null && s.on && s.lockUntil > now) {
        if (v == null || v > s.markVolume) 0 else if (v == s.markVolume) s.markPage else pages.count
    } else pages.count
    if (active.isEmpty()) return legacy
    return key(pages, active, v) {
        val limit by produceState(-1) {
            value = withContext(Dispatchers.IO) { pages.allowedCount(v, link.pace.reading, active) }
            while (value > 0) {
                kotlinx.coroutines.delay(1000)
                if (!withContext(Dispatchers.IO) { pages.unchanged() }) value = 0
            }
        }
        minOf(limit, legacy)
    }
}

internal fun PaceLink.pause(pages: Pages, n: Int) {
    val c = pace.engine.of(mediaId).cadence ?: return
    val v = volume ?: return
    val at = System.currentTimeMillis()
    val proof = pages.proof(n)
    val anchor = if (proof == null) pages.localAnchor(n) else null
    pace.reading.pause(mediaId, Boundary(v, n, proof), c, at = at, anchor = anchor)
}
