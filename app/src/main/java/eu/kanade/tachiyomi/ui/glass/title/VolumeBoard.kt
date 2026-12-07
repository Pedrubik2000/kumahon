package eu.kanade.tachiyomi.ui.glass.title

class VolumeBoard(val cells: List<VolumeCell>, val reading: Int?, val readUpTo: Int) {

    enum class Pick { ALL, READ, UNREAD_HERE, NOT_FETCHED }

    data class DeleteSummary(val goes: List<Int>, val reading: List<Int>, val stays: List<Int>, val queued: List<Int>)

    val locked: Set<Int> = cells.filter { it.number == reading || (it.local != null && !it.local.read && it.local.lastPageRead > 0) }
        .mapTo(linkedSetOf()) { it.number }

    val selectable: Set<Int> = cells.filter { it.local != null && it.number !in locked }.mapTo(linkedSetOf()) { it.number }

    val selectRead: Set<Int> =
        cells.filter { it.number in selectable && it.number <= readUpTo && (it.local == null || it.state == VolState.READ) }
            .mapTo(linkedSetOf()) { it.number }

    fun picked(raw: Set<Int>): Set<Int> = raw intersect cells.mapNotNullTo(mutableSetOf()) { c -> c.number.takeIf { it !in locked } }

    fun pick(kind: Pick): Set<Int> = cells.filter {
        it.number !in locked &&
            when (kind) {
                Pick.ALL -> true
                Pick.READ -> it.state == VolState.READ
                Pick.UNREAD_HERE -> it.local != null && it.state != VolState.READ
                Pick.NOT_FETCHED -> it.local == null && (it.state == VolState.NONE || it.state == VolState.FAILED)
            }
    }.mapTo(linkedSetOf()) { it.number }

    fun range(a: Int, b: Int): Set<Int> =
        cells.filter { it.number in minOf(a, b)..maxOf(a, b) && it.number !in locked }.mapTo(linkedSetOf()) { it.number }

    fun deletable(picked: Set<Int>): Set<Int> = selectable intersect picked

    fun gettable(picked: Set<Int>): List<Int> =
        cells.filter { it.number in picked && it.local == null && it.state in setOf(VolState.NONE, VolState.FAILED, VolState.READ) }
            .map { it.number }

    fun upTo(n: Int): Set<Int> = cells.filter { it.local != null && it.number <= n }.mapTo(linkedSetOf()) { it.number }

    fun deleteSummary(goes: Set<Int>): DeleteSummary {
        val here = cells.filter { it.local != null }.map { it.number }
        return DeleteSummary(
            goes = here.filter { it in goes && it !in locked },
            reading = here.filter { it in locked },
            stays = here.filter { it !in goes && it !in locked },
            queued = cells.filter { it.state == VolState.QUEUED || it.state == VolState.DOWNLOADING }.map { it.number },
        )
    }

    fun readOnlyHere(picked: Set<Int>): List<Int> =
        cells.filter { it.number in picked && it.number > readUpTo && it.local?.read == true }.map { it.number }
}
