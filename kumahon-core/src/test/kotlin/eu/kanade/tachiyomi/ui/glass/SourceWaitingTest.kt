package eu.kanade.tachiyomi.ui.glass

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class SourceWaitingTest {
    @Test
    fun `waits only when nothing unread is here and the next volume is past every fresh source`() {
        SourceWaiting.waitingFor(left = 2, next = 17, unreadHere = false, cachedMax = 16) shouldBe 17
        SourceWaiting.waitingFor(2, 17, false, 15) shouldBe 17
        SourceWaiting.waitingFor(2, 17, false, 17) shouldBe null // a source has it
        SourceWaiting.waitingFor(2, 17, true, 16) shouldBe null // an unread volume is here: readable
        SourceWaiting.waitingFor(0, 17, false, 16) shouldBe null // caught up
        SourceWaiting.waitingFor(null, 17, false, 16) shouldBe null // no count
        SourceWaiting.waitingFor(2, 17, false, null) shouldBe null // no (fresh) cache: readable, as today
    }

    @Test
    fun `the volume waited for is the lowest not read`() {
        val n = listOf(1.0, 2.0, 3.0, 5.0)
        SourceWaiting.nextToRead(n, listOf(true, true, true, true), progress = 3, read = 4) shouldBe 4 // 4 is missing
        SourceWaiting.nextToRead(n, listOf(true, true, true, true), progress = 0, read = 4) shouldBe 4
        SourceWaiting.nextToRead(listOf(1.0, 2.0), listOf(true, true), progress = 5, read = 5) shouldBe 6 // AniList progress covers 1-5
        SourceWaiting.nextToRead(listOf(1.0, 2.0), listOf(true, false), progress = 0, read = 1) shouldBe 2 // here but not read
        SourceWaiting.nextToRead(null, emptyList(), progress = 3, read = 3) shouldBe 4 // no file list
        SourceWaiting.nextToRead(emptyList(), emptyList(), progress = 0, read = 0) shouldBe 1
    }

    @Test
    fun `an unread volume past the read count makes a title readable`() {
        // read 3, volumes 1-3 here read: nothing to read here
        SourceWaiting.hasUnreadHere(listOf(1.0, 2.0, 3.0), listOf(true, true, true), 3) shouldBe false
        // volume 5 here, not read, past the read count: readable (the next one is 4, but 5 can be read)
        SourceWaiting.hasUnreadHere(listOf(1.0, 2.0, 3.0, 5.0), listOf(true, true, true, false), 3) shouldBe true
        // a volume past the count that is read does not count
        SourceWaiting.hasUnreadHere(listOf(5.0), listOf(true), 3) shouldBe false
        SourceWaiting.hasUnreadHere(listOf(5.0), emptyList(), 3) shouldBe true // no flag = unread
        SourceWaiting.hasUnreadHere(emptyList(), emptyList(), 3) shouldBe false
    }
}
