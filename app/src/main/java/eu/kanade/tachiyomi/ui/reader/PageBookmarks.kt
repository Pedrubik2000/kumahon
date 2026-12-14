package eu.kanade.tachiyomi.ui.reader

import android.app.Application
import android.content.Context
import chimahon.reader.PageBookmarkLogic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

object PageBookmarks {

    private val prefs by lazy {
        Injekt.get<Application>().getSharedPreferences("kumahon_page_bookmarks", Context.MODE_PRIVATE)
    }

    private val state: MutableStateFlow<Map<Long, Set<Int>>> by lazy {
        MutableStateFlow(
            prefs.all.mapNotNull { (key, value) ->
                val id = key.toLongOrNull() ?: return@mapNotNull null
                val pages = PageBookmarkLogic.parse(value as? String)
                if (pages.isEmpty()) null else id to pages
            }.toMap(),
        )
    }

    val all: StateFlow<Map<Long, Set<Int>>> get() = state

    fun warm() {
        state.value
    }

    fun pages(chapterId: Long): Set<Int> = state.value[chapterId].orEmpty()

    fun toggle(chapterId: Long, shown: List<Int>): Int? {
        val (pages, added) = PageBookmarkLogic.toggle(pages(chapterId), shown)
        val e = prefs.edit()
        if (pages.isEmpty()) e.remove(chapterId.toString()) else e.putString(chapterId.toString(), PageBookmarkLogic.encode(pages))
        e.apply()
        state.update { if (pages.isEmpty()) it - chapterId else it + (chapterId to pages) }
        return added
    }
}
