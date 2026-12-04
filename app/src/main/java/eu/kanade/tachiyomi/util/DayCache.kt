package eu.kanade.tachiyomi.util

import android.app.Application
import eu.kanade.tachiyomi.data.track.TrackerManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import java.io.File
import java.security.MessageDigest

/**
 * Internet answers kept on disk for a day (Pedro, 2026-12-03: ask again after a day or after his own change).
 * Discover's browse pages took ~0.9 s each on every visit and AniList limits requests per minute.
 * One file per (kind, key) in filesDir/netcache. List states in a saved answer are taken from his list cache
 * instead (Discover), so a status changed anywhere shows at once.
 */
object DayCache {
    private const val DAY = 24 * 60 * 60 * 1000L
    private val app: Application by injectLazy()
    private val dir by lazy { File(app.filesDir, "netcache") }

    /** The AniList account signed in ("" when none): another account's answers (its list entries) are not this one's. */
    private val account get() = runCatching { Injekt.get<TrackerManager>().aniList.getUsername() }.getOrDefault("")

    private fun file(kind: String, key: String): File {
        val hash = MessageDigest.getInstance("SHA-1").digest("$account/$key".toByteArray()).joinToString("") { "%02x".format(it) }
        return File(dir, "$kind-$hash")
    }

    /** The saved answer when it is less than a day old, else null. */
    fun get(kind: String, key: String): String? = runCatching {
        file(kind, key).takeIf { it.isFile && System.currentTimeMillis() - it.lastModified() < DAY }?.readText()
    }.getOrNull()

    fun put(kind: String, key: String, value: String) {
        runCatching {
            dir.mkdirs()
            // answers older than a day are never read again: the folder must not only grow
            val old = System.currentTimeMillis() - DAY
            dir.listFiles { f -> f.lastModified() < old }?.forEach { it.delete() }
            val f = file(kind, key)
            val tmp = File(dir, f.name + ".tmp")
            tmp.writeText(value)
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }
    }
}
