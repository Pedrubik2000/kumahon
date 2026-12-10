package tachiyomi.domain.history.model

data class SearchHistory(
    val id: Long,
    val scope: String,
    val query: String,
    val lastSearchedAt: Long,
) {
    companion object {
        const val MAX_ITEMS_PER_SCOPE = 20L
    }
}
