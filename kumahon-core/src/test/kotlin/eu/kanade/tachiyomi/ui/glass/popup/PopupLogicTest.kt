package eu.kanade.tachiyomi.ui.glass.popup

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.ZoneOffset

class PopupLogicTest {

    @Test
    fun `the bar follows the card`() {
        PopupLogic.bar("u", false) shouldBe PopupLogic.Bar.MINE
        PopupLogic.bar("d", true) shouldBe PopupLogic.Bar.RATE_DUE
        PopupLogic.bar("b", false) shouldBe PopupLogic.Bar.RATE_DUE
        PopupLogic.bar("k", true) shouldBe PopupLogic.Bar.RATE_EARLY
        PopupLogic.bar("k", false) shouldBe PopupLogic.Bar.MINE // known by a list, no card to rate
        PopupLogic.stateName(null) shouldBe "u"
        PopupLogic.stateName("x") shouldBe "u"
    }

    @Test
    fun `status line`() {
        val day = 86_400_000L
        val created = 1_700_000_000_000L // 14 Nov 2023
        val now = created + 10 * day
        PopupLogic.statusLine("u", null, null, now, ZoneOffset.UTC) shouldBe "New"
        PopupLogic.statusLine("k", null, null, now, ZoneOffset.UTC) shouldBe "Known"
        PopupLogic.statusLine("d", created, now - 1, now, ZoneOffset.UTC) shouldBe "Mined 14 Nov · due today"
        PopupLogic.statusLine("b", created, null, now, ZoneOffset.UTC) shouldBe "Mined 14 Nov · not rated yet"
        PopupLogic.statusLine("k", created, now + 5 * day + 1000, now, ZoneOffset.UTC) shouldBe "Mined 14 Nov · next review in 5 d"
    }
}
