package eu.kanade.tachiyomi.ui.glass.popup

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The pure parts of the reader's lookup popup (option D, "Thumb bar"): pitch drawing data, furigana, the status line and the bottom bar mode. */
object PopupLogic {

    // ── word state, status line, bar ─────────────────────────────────────

    /** The word's state as the page colours it: u new (red), d due (green), b mined and never rated (blue), k known (white). */
    fun stateName(state: String?): String = when (state) { "u", "d", "b", "k" -> state; else -> "u" }

    enum class Bar { MINE, RATE_DUE, RATE_EARLY }

    /** The bottom bar: no card of its own = Mark known + Mine; a card that is due (or never rated) = rate it; any other card = rate early. */
    fun bar(state: String, hasCard: Boolean): Bar = when {
        state == "d" || state == "b" -> Bar.RATE_DUE
        state == "k" && hasCard -> Bar.RATE_EARLY
        else -> Bar.MINE
    }

    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

    /**
     * The status line under the headword: "New", "Known", "Mined 12 Nov · due today", "Mined 12 Nov · not rated yet",
     * "Mined 12 Nov · next review in 5 d". [created] / [due] are the card's times (ms) when kumahon has it, else null.
     */
    fun statusLine(state: String, created: Long?, due: Long?, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val mined = created?.let { "Mined " + dayMonth.format(Instant.ofEpochMilli(it).atZone(zone)) } ?: "Mined"
        return when (state) {
            "d" -> "$mined · due today"
            "b" -> "$mined · not rated yet"
            "k" -> if (created == null) "Known" else {
                val days = due?.let { ((it - now) / 86_400_000L).toInt().coerceAtLeast(1) }
                if (days == null) mined else "$mined · next review in $days d"
            }
            else -> "New"
        }
    }

    /** The line beside the card icon above the rating buttons. */
    fun barLine(bar: Bar): String = when (bar) {
        Bar.RATE_DUE -> "Card due · rate it"
        Bar.RATE_EARLY -> "Not due · rate early"
        Bar.MINE -> ""
    }

    /** The button that is white (the likely answer) is Good. */
    val RATINGS = listOf("Again", "Hard", "Good", "Easy")
}
