package mihon.feature.stats.capture

import java.security.MessageDigest
import java.util.UUID

internal const val PAGE_EXPOSURE_POLICY = "reader-page-v1"

internal fun activeMillis(previousAt: Long, now: Long, idleMs: Long): Long =
    (now - previousAt).coerceIn(0L, idleMs)

internal fun isIdleGap(previousAt: Long, now: Long, idleMs: Long): Boolean = now - previousAt > idleMs

internal fun pageCharacters(text: String): Pair<Long, Long> {
    val points = text.codePoints().filter { !Character.isWhitespace(it) }.toArray()
    return points.size.toLong() to points.distinct().size.toLong()
}

internal fun pageLocator(chapterId: Long, pageIndex: Int): String = "$chapterId:$pageIndex"

internal const val MIN_PAGE_MILLIS = 1_000L

internal fun keepsPage(sessionOpen: Boolean, activeMs: Long): Boolean = sessionOpen || activeMs >= MIN_PAGE_MILLIS

internal fun isRepeat(previousLocator: String?, locator: String): Boolean = previousLocator == locator

internal fun pageHash(locator: String): String =
    MessageDigest.getInstance("SHA-1")
        .digest(locator.toByteArray())
        .joinToString("") { "%02x".format(it) }

internal fun pageUnitUuid(titleId: String, locator: String): String =
    UUID.nameUUIDFromBytes("$titleId|page|$locator".toByteArray()).toString()
