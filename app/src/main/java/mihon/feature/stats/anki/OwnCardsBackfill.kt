package mihon.feature.stats.anki

import android.content.Context
import chimahon.srs.Cards
import com.canopus.chimareader.data.AnkiStats
import com.canopus.chimareader.data.AnkiStatsStorage
import eu.kanade.tachiyomi.ui.dictionary.DictionaryPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Instant
import java.time.ZoneId

/**
 * kumahon: the cards of the own store made before own cards were counted (2026-11-29) enter Stats' card counter once
 * ([AnkiStatsStorage], read by LegacyStatsImporter), by the day each was made. Later cards are counted when they are
 * made (AnkiCardCreator's own-store branch).
 */
object OwnCardsBackfill {
    private const val PREFS = "kumahon_stats"
    private const val DONE = "own_cards_counted"

    /** App start, in the background, once per install. Never throws. */
    fun runOnStart(context: Context) {
        val app = context.applicationContext
        val started = System.currentTimeMillis()
        Cards.later {
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getBoolean(DONE, false)) return@later
            // a card without a meaning is the local copy of a kumapie card made by rating it in the popup, not a mined one
            val own = perDay(Cards.store(app).cards().filter { it.meaning.isNotBlank() }.map { it.created }, started, ZoneId.systemDefault())
            var add = emptyMap<String, Int>()
            synchronized(AnkiStatsStorage) { // AnkiStatsStorage.addCard's lock: a card mined right now is neither lost nor overwritten
                val all = AnkiStatsStorage.loadAll(app).toMutableList()
                add = missing(own, all.groupBy { it.dateKey }.mapValues { (_, day) -> day.sumOf { it.mangaCards + it.novelCards } })
                if (add.isNotEmpty()) {
                    // the active Mining profile, as a card mined today gets; no title: the card only knows its title's name
                    val profile = runCatching { Injekt.get<DictionaryPreferences>().profileStore.getActiveProfile().id }.getOrDefault("")
                    add.forEach { (day, n) ->
                        val entry = all.find { it.dateKey == day && it.profileId == profile && it.titleId == null }
                        if (entry != null) entry.mangaCards += n else all += AnkiStats(day, mangaCards = n, profileId = profile)
                    }
                    AnkiStatsStorage.saveAll(app, all)
                }
            }
            // ponytail: dropped when the start-up import still runs (unique work, KEEP): the numbers then show after the next start
            if (add.isNotEmpty()) mihon.feature.stats.legacy.LegacyStatsImportJob.start(app)
            // ponytail: a crash between the save and this line counts the days again at the next start; `missing` then adds 0
            prefs.edit().putBoolean(DONE, true).apply()
            android.util.Log.i("kumahon", "own cards counted in Stats: ${add.values.sum()} on ${add.size} days")
        }
    }

    /** Own cards per local day ("2026-11-29"), only those made before [before] (later ones count themselves). */
    internal fun perDay(created: List<Long>, before: Long, zone: ZoneId): Map<String, Int> =
        created.filter { it in 1 until before }
            .groupingBy { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toString() }
            .eachCount()

    /**
     * What to add per day so the counter reaches the own cards of that day: a card that also went to AnkiDroid was
     * counted when it was made, so a day already at or above its own cards gets nothing.
     */
    internal fun missing(own: Map<String, Int>, counted: Map<String, Int>): Map<String, Int> =
        own.mapValues { (day, n) -> n - (counted[day] ?: 0) }.filterValues { it > 0 }
}
