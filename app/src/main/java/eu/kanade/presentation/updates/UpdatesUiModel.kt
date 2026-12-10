package eu.kanade.presentation.updates

import eu.kanade.tachiyomi.ui.updates.UpdatesItem
import java.time.LocalDate

sealed interface UpdatesUiModel {
    data class Header(val date: LocalDate, val mangaCount: Int) : UpdatesUiModel
    open class Item(open val item: UpdatesItem, open val isExpandable: Boolean = false) : UpdatesUiModel
    data class Leader(override val item: UpdatesItem, override val isExpandable: Boolean) : Item(item)
}
