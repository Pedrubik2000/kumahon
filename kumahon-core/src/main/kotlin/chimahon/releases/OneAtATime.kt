package chimahon.releases

import kotlinx.coroutines.sync.Mutex

class OneAtATime {
    private val gate = Mutex()

    suspend fun <T> tryRun(block: suspend () -> T): T? {
        if (!gate.tryLock()) return null
        try {
            return block()
        } finally {
            gate.unlock()
        }
    }
}
