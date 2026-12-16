package eu.kanade.tachiyomi.ui.reader

internal fun <T> shiftsDoublePage(currentPage: Int, pages: List<T>?, wide: (T) -> Boolean): Boolean {
    val page = currentPage.coerceAtLeast(0)
    return (page + (pages?.take(page)?.count(wide) ?: 0)) % 2 != 0
}
