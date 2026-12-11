package chimahon.anilist

import okhttp3.Interceptor
import java.util.concurrent.atomic.AtomicBoolean

object AniListPacing {

    const val PER_MINUTE = 28

    const val DEFAULT_WAIT = 61_000L
    private const val MAX_WAIT = 5 * 60_000L

    @Volatile
    var blockedUntil = 0L

    fun retryAfterMillis(header: String?): Long =
        header?.trim()?.toLongOrNull()?.let { (it * 1000).coerceIn(1000, MAX_WAIT) } ?: DEFAULT_WAIT

    fun waitBeforePass(attempt: Int, blockedUntil: Long, now: Long): Long = when {
        blockedUntil > now -> blockedUntil - now
        attempt == 0 -> 0
        else -> DEFAULT_WAIT
    }

    suspend fun <T> onePass(running: AtomicBoolean, block: suspend () -> T): T? {
        if (!running.compareAndSet(false, true)) return null
        return try {
            block()
        } finally {
            running.set(false)
        }
    }

    val interceptor = Interceptor { chain ->
        val wait = blockedUntil - System.currentTimeMillis()
        if (wait > 0) Thread.sleep(wait)
        chain.proceed(chain.request()).also {
            if (it.code == 429) blockedUntil = System.currentTimeMillis() + retryAfterMillis(it.header("Retry-After"))
        }
    }
}
