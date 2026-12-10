package eu.kanade.presentation.history

import tachiyomi.domain.history.model.HistoryWithRelations
import java.time.LocalDate

sealed interface HistoryUiModel {
    data class Header(val date: LocalDate) : HistoryUiModel
    // KMK -->
    data class Item(val item: HistoryWithRelations) : HistoryUiModel
    // KMK <--
}
