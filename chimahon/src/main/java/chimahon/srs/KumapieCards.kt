package chimahon.srs

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import chimahon.mine.MineCard
import chimahon.mine.MineResult
import kumahub.srs.CardWire
import kumahub.srs.Srs
import kumahub.srs.WordKey
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

class KumapieCards(private val context: Context, private val authority: String) {
    class Row(val key: String, val card: Srs.Card, val hasState: Boolean = false)

    companion object {
        val AUTHORITIES = listOf("io.github.pedrubik2000.kumapie.cards", "io.github.pedrubik2000.kumapie.cards.debug")

        private val mined = ConcurrentHashMap<Long, CardWire.Wire>()

        fun authorityOf(resolves: (String) -> Boolean): String? = AUTHORITIES.firstOrNull(resolves)

        fun of(context: Context): KumapieCards? =
            authorityOf { context.packageManager.resolveContentProvider(it, 0) != null }?.let { KumapieCards(context.applicationContext, it) }

        fun wire(word: String, reading: String, sentence: String, meaning: String, show: String?, episode: String?, image: String?, now: Long): CardWire.Wire? {
            val fields = JSONObject().put("Reading", reading).apply { if (image != null) put("Image", "<img src=\"$image\">") }.toString()
            return CardWire.of(Srs.Card(0, 0, 0, WordKey.furigana(word, reading), sentence, meaning, fields, "kumahon", show, episode, null, now, now, null, null, null, null))
        }

        fun deleted(w: CardWire.Wire, now: Long): CardWire.Wire =
            w.copy(tags = (w.tags.split(' ').filter { it.isNotBlank() && it != Srs.DELETED } + Srs.DELETED).joinToString(" "), modified = maxOf(now, w.modified + 1))

        fun <K> answerId(retry: MutableMap<K, Long>, card: K, now: Long): Long = retry.remove(card) ?: Srs.newId(now)

        fun imageName(now: Long, rand: Int = Random.nextInt(1000)) = "kumahon_${now}_$rand.webp"
    }

    private fun uri(path: String, key: String? = null, word: String? = null): Uri = Uri.parse("content://$authority/$path").buildUpon()
        .apply { if (key != null) appendQueryParameter("key", key).appendQueryParameter("word", word) }.build()

    private fun rows(c: Cursor?): List<Row> = c?.use {
        fun s(n: String) = it.getColumnIndexOrThrow(n).let { i -> if (it.isNull(i)) null else it.getString(i) }
        fun l(n: String) = it.getColumnIndexOrThrow(n).let { i -> if (it.isNull(i)) null else it.getLong(i) }
        fun opt(vararg n: String) = n.map(it::getColumnIndex).firstOrNull { i -> i >= 0 }
        val stability = opt("stability")
        val difficulty = opt("difficulty")
        val last = opt("lastReview", "last_review")
        val hasState = stability != null && difficulty != null && last != null
        fun d(i: Int?) = i?.takeUnless(it::isNull)?.let(it::getDouble)
        buildList {
            while (it.moveToNext()) {
                val diff = d(difficulty)
                add(Row(s("key")!!, Srs.Card(l("id")!!, 0, 0, s("word")!!, s("sentence").orEmpty(), s("meaning").orEmpty(), s("fields") ?: "{}",
                    s("tags").orEmpty(), s("show"), s("episode"), l("scene")?.toInt(), l("created") ?: 0, l("modified") ?: 0,
                    d(stability)?.takeIf { diff != null }, diff, last?.takeUnless(it::isNull)?.let(it::getLong), l("due")), hasState))
            }
        }
    } ?: throw IllegalStateException("kumapie cards provider answered nothing")

    fun due(): List<Row> = rows(context.contentResolver.query(uri("due"), null, null, null, null))

    fun card(key: String, word: String): Row? = rows(context.contentResolver.query(uri("card", key, word), null, null, null, null)).firstOrNull()

    fun card(word: String, reading: String, now: Long = System.currentTimeMillis()): Row? =
        wire(word, reading, "", "", null, null, null, now)?.let { card(it.key, it.word) }

    fun insert(w: CardWire.Wire) {
        context.contentResolver.insert(uri("card"), ContentValues().apply { put("card", CardWire.json(w).toString()) })
            ?: throw IllegalStateException("kumapie refused card ${w.key}")
    }

    fun rate(key: String, word: String, rating: Int, id: Long): Int =
        context.contentResolver.update(uri("rate", key, word), ContentValues().apply { put("rating", rating); put("id", id) }, null, null)

    fun rate(row: Row, rating: Int, retry: MutableMap<String, Long>): Int {
        val id = answerId(retry, row.key, System.currentTimeMillis())
        return try { rate(row.key, row.card.word, rating, id) } catch (e: Exception) { retry[row.key] = id; throw e }
    }

    fun writeFile(name: String, bytes: ByteArray) {
        require(CardWire.safe(name)) { "bad media name $name" }
        (context.contentResolver.openOutputStream(uri("media/$name"), "w") ?: throw IllegalStateException("kumapie gave no file for $name")).use { it.write(bytes) }
    }

    fun mine(m: MineCard, meaning: String, count: () -> Unit, now: Long = System.currentTimeMillis()): MineResult {
        val plain = wire(m.word, m.reading, m.sentence, meaning, m.show, m.episode, null, now) ?: return MineResult.Failed("No card for this word")
        val had = card(plain.key, plain.word)?.card
        if (had != null && Srs.DELETED !in had.tags.split(' ')) return MineResult.Added(had.id, fresh = false)
        val image = m.image?.let { bytes -> imageName(now).also { writeFile(it, bytes) } }
        val w = (if (image == null) plain else wire(m.word, m.reading, m.sentence, meaning, m.show, m.episode, image, now)!!)
            .let { if (had != null) it.copy(modified = maxOf(now, had.modified + 1)) else it }
        insert(w)
        val id = card(w.key, w.word)?.card?.id ?: throw IllegalStateException("kumapie lost card ${w.key}")
        mined[id] = w
        count()
        chimahon.ocr.KumapieColours.clear()
        return MineResult.Added(id, fresh = true)
    }

    fun undoMine(id: Long, now: Long = System.currentTimeMillis()): Boolean? {
        val w = mined[id] ?: return false
        val current = card(w.key, w.word)?.card?.let(CardWire::of) ?: return false
        if (Srs.DELETED in current.tags.split(' ')) return null.also { mined.remove(id) }
        insert(deleted(current, now))
        mined.remove(id)
        return true
    }
}
