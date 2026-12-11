package eu.kanade.tachiyomi.data.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class HubPlacesTest {
    @Test
    fun `a failing hub step does not stop the chapter from opening`(): Unit = runBlocking {
        var opened = false
        HubPlaces.attempt { error("boom") }
        opened = true
        assertEquals(true, opened)
    }

    @Test
    fun `cancellation still propagates`(): Unit {
        assertThrows(CancellationException::class.java) { runBlocking { HubPlaces.attempt { throw CancellationException("x") } } }
    }
}
