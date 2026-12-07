package eu.kanade.tachiyomi.ui.reader

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class OcrPageCache<K : Any, V : Any>(private val max: Int) {
    private val mutex = Mutex()
    private val entries = LinkedHashMap<K, V>()
    private val inFlight = mutableMapOf<K, Deferred<V>>()

    suspend fun get(key: K): V? = mutex.withLock { entries[key] }

    suspend fun put(key: K, value: V) = mutex.withLock {
        entries[key] = value
        while (entries.size > max) entries.remove(entries.keys.first())
    }

    suspend fun load(key: K, start: () -> Deferred<V>): V {
        val job = mutex.withLock { inFlight.getOrPut(key, start) }
        return try {
            job.await()
        } finally {
            mutex.withLock { if (inFlight[key] === job) inFlight.remove(key) }
        }
    }
}
