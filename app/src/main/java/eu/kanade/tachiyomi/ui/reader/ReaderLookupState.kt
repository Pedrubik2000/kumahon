package eu.kanade.tachiyomi.ui.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage

data class OcrPopupState(
    val lookupString: String,
    val fullText: String,
    val charOffset: Int,
    val repository: chimahon.DictionaryRepository,
    val anchorX: Float,
    val anchorY: Float,
    val anchorWidth: Float = 0f,
    val anchorHeight: Float = 0f,
    val isVertical: Boolean,
    val activeProfile: chimahon.anki.AnkiProfile,
    val mediaInfo: chimahon.MediaInfo? = null,
    val sourcePage: ReaderPage? = null,
    val deferredLookup: kotlinx.coroutines.Deferred<chimahon.DictionaryRepository.LookupResult2>? = null,
)

internal data class OcrSelectionPanelState(
    val text: String,
    val anchorX: Float,
    val anchorY: Float,
    val anchorWidth: Float,
    val anchorHeight: Float,
)

internal class ReaderLookupState {
    var popup by mutableStateOf<OcrPopupState?>(null)
        private set
    var visible by mutableStateOf(false)
        private set
    var panel by mutableStateOf<OcrSelectionPanelState?>(null)
        private set

    val composed get() = popup != null || visible

    fun show(state: OcrPopupState) {
        popup = state
        panel = null
        visible = true
    }

    fun hide() {
        visible = false
    }

    fun showPanel(state: OcrSelectionPanelState) {
        visible = false
        panel = state
    }

    fun closePanel() {
        panel = null
    }

    fun moveAnchor(x: Float, y: Float, width: Float, height: Float) {
        popup = popup?.copy(anchorX = x, anchorY = y, anchorWidth = width, anchorHeight = height)
    }
}
