package eu.kanade.tachiyomi.ui.reader

import chimahon.anki.AnkiProfile
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import org.junit.jupiter.api.Test

class ReaderLookupStateTest {

    private val popup = OcrPopupState("給食", "給食センター", 0, mockk(relaxed = true), 1f, 2f, isVertical = false, activeProfile = AnkiProfile.EMPTY)
    private val panel = OcrSelectionPanelState("給食", 0f, 0f, 10f, 10f)

    @Test
    fun `showing the popup closes the panel`() {
        val state = ReaderLookupState()
        state.showPanel(panel)
        state.show(popup)
        state.panel shouldBe null
        state.visible shouldBe true
    }

    @Test
    fun `a hidden popup stays composed with its last lookup`() {
        val state = ReaderLookupState()
        state.show(popup)
        state.showPanel(panel)
        state.visible shouldBe false
        state.composed shouldBe true
        state.popup shouldBe popup
    }

    @Test
    fun `moving the anchor keeps the lookup`() {
        val state = ReaderLookupState()
        state.moveAnchor(5f, 6f, 7f, 8f)
        state.popup shouldBe null
        state.show(popup)
        state.moveAnchor(5f, 6f, 7f, 8f)
        state.popup shouldBe popup.copy(anchorX = 5f, anchorY = 6f, anchorWidth = 7f, anchorHeight = 8f)
    }
}
