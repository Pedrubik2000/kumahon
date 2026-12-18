package chimahon.srs

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import chimahon.mine.KumapieWire
import chimahon.mine.MineCard
import chimahon.mine.MineResult
import kumahub.srs.CardWire
import kumahub.srs.LocalCards
import kumahub.srs.Srs
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

class KumapieCards(private val context: Context, private val authority: String) {
    class Row(val key: String, val card: Srs.Card, val hasState: Boolean = false)

    companion object {
        val AUTHORITIES = listOf("io.github.pedrubik2000.kumapie.cards", "io.github.pedrubik2000.kumapie.cards.debug")

        private val seen = ConcurrentHashMap<Long, Pair<String, String>>()
        private var probedAt = 0L
        private var found: String? = null

        fun authorityOf(resolves: (String) -> Boolean): String? = AUTHORITIES.firstOrNull(resolves)

        @Synchronized
        fun of(context: Context): KumapieCards? {
            if (found == null && android.os.SystemClock.elapsedRealtime() - probedAt > 60_000 || probedAt == 0L) {
                found = authorityOf { context.packageManager.resolveContentProvider(it, 0) != null }?.takeIf { a ->
                    try {
                        context.contentResolver.query(Uri.parse("content://$a/card?key=&word="), null, null, null, null)?.close()
                        true
                    } catch (e: SecurityException) {
                        android.util.Log.w("kumahon", "kumapie cards refused this build, own store stays: $e")
                        false
                    } catch (e: Exception) {
                        true
                    }
                }
                probedAt = android.os.SystemClock.elapsedRealtime().coerceAtLeast(1)
            }
            return found?.let { KumapieCards(context.applicationContext, it) }
        }

        fun deleted(w: CardWire.Wire, now: Long): CardWire.Wire =
            w.copy(tags = (w.tags.split(' ').filter { it.isNotBlank() && it != Srs.DELETED } + Srs.DELETED).joinToString(" "), modified = maxOf(now, w.modified + 1))

        const val RETRY_MS = 10 * 60_000L

        fun <K> answerId(retry: MutableMap<K, Long>, card: K, now: Long): Long =
            retry.remove(card)?.takeIf { now - it / 1000 < RETRY_MS } ?: Srs.newId(now)

        fun imageName(now: Long, rand: Int = Random.nextInt(1000)) = "kumahon_${now}_$rand.webp"

        private val PICTURE = Regex(""".*\.(jpe?g|png|webp|avif|gif)""", RegexOption.IGNORE_CASE)

        fun pictureOf(fields: String): String? = CardWire.media(fields).firstOrNull { PICTURE.matches(it) }

        fun gone(card: Srs.Card) = Srs.DELETED in card.tags.split(' ')
    }

    fun askSettings(): Boolean = runCatching {
        context.contentResolver.call(Uri.parse("content://$authority"), "settings-sync", null, null)?.getBoolean("asked") ?: false
    }.getOrDefault(false)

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
    }?.onEach { seen[it.card.id] = it.key to it.card.word } ?: throw IllegalStateException("kumapie cards provider answered nothing")

    fun due(): List<Row> = rows(context.contentResolver.query(uri(LocalCards.Provider.DUE), null, null, null, null))

    fun card(key: String, word: String): Row? = rows(context.contentResolver.query(uri(LocalCards.Provider.CARD, key, word), null, null, null, null)).firstOrNull()

    fun card(word: String, reading: String, now: Long = System.currentTimeMillis()): Row? =
        KumapieWire.card(word, reading, "", "", null, null, null, now)?.let { card(it.key, it.word) }

    fun byId(id: Long): Row? = seen[id]?.let { (key, word) -> card(key, word) }

    fun known(): Map<Long, Pair<String, String>> = HashMap(seen)

    fun insert(w: CardWire.Wire) {
        context.contentResolver.insert(uri(LocalCards.Provider.CARD), ContentValues().apply { put("card", CardWire.json(w).toString()) })
            ?: throw IllegalStateException("kumapie refused card ${w.key}")
    }

    fun rate(key: String, word: String, rating: Int, id: Long, device: String? = null): Int =
        context.contentResolver.update(uri(LocalCards.Provider.RATE, key, word), ContentValues().apply { put("rating", rating); put("id", id); if (device != null) put("device", device) }, null, null)

    fun undo(device: String): Long? {
        val b = call(LocalCards.Provider.UNDO, android.os.Bundle().apply { putString("device", device) }) ?: throw IllegalStateException("kumapie did not answer undo")
        if (!b.getBoolean("undone")) return null
        val o = org.json.JSONObject(b.getString("card") ?: return null)
        val id = o.optLong("id").takeIf { o.has("id") } ?: return null
        seen[id] = o.optString("key") to o.optString("word")
        return id
    }

    fun mediaFile(name: String): android.os.ParcelFileDescriptor? =
        if (!CardWire.safe(name)) null else runCatching { context.contentResolver.openFileDescriptor(uri("media/$name"), "r") }.getOrNull()

    fun rate(row: Row, rating: Int, retry: MutableMap<String, Long>): Int {
        val id = answerId(retry, row.key, System.currentTimeMillis())
        return try { rate(row.key, row.card.word, rating, id) } catch (e: Exception) { if (e is IllegalStateException && refused(row.key, row.card.word)) 0 else { retry[row.key] = id; throw e } }
    }

    fun delete(key: String, word: String): Boolean =
        call(LocalCards.Provider.DELETE, android.os.Bundle().apply { putString("key", key); putString("word", word) }) != null

    fun refused(key: String, word: String): Boolean = runCatching {
        card(key, word)?.card?.tags?.split(' ')?.let { Srs.DELETED in it || "suspended" in it } ?: true
    }.getOrDefault(false)

    fun mainHub(): FollowHub.Main? = call(LocalCards.Provider.HUB)?.let { b -> LocalCards.Hub.of(b::getString) }?.let { FollowHub.Main(it.hub, it.hubApp, it.hubName) }

    fun sibling(secret: String): FollowHub.Sibling? = call(LocalCards.Provider.SIBLING, android.os.Bundle().apply { putString("secret", secret) })
        ?.let { b -> LocalCards.Sibling.of(b::getString) }?.let { FollowHub.Sibling(it.name, it.hubName) }

    fun settingsPull(device: String, body: ByteArray, sig: String): kumahub.srs.hub.HubServer.Reply? =
        call(LocalCards.Provider.SETTINGS_PULL, android.os.Bundle().apply { putString("device", device); putByteArray("body", body); putString("sig", sig) })
            ?.let { b -> kumahub.srs.hub.HubServer.Reply(b.getInt("status"), b.getByteArray("body") ?: ByteArray(0), b.getString("sig")) }

    private fun call(method: String, extras: android.os.Bundle? = null): android.os.Bundle? =
        runCatching { context.contentResolver.call(Uri.parse("content://$authority"), method, null, extras) }
            .onFailure { android.util.Log.w("kumahon", "kumapie $method: $it") }.getOrNull()

    fun writeFile(name: String, bytes: ByteArray) {
        require(CardWire.safe(name)) { "bad media name $name" }
        (context.contentResolver.openOutputStream(uri("media/$name"), "w") ?: throw IllegalStateException("kumapie gave no file for $name")).use { it.write(bytes) }
    }

    fun picture(card: Srs.Card): File? = pictureOf(card.fields)?.let { name ->
        File(context.cacheDir, "kumapie_media/$name").takeIf { it.isFile } ?: runCatching {
            val f = File(context.cacheDir, "kumapie_media/$name").apply { parentFile?.mkdirs() }
            val tmp = File(f.path + ".part")
            context.contentResolver.openInputStream(uri("media/$name"))!!.use { i -> tmp.outputStream().use { i.copyTo(it) } }
            f.takeIf { tmp.renameTo(it) }
        }.getOrNull()
    }

    fun mine(m: MineCard, meaning: String, count: () -> Unit, now: Long = System.currentTimeMillis()): MineResult {
        val plain = KumapieWire.card(m, meaning, null, now) ?: return MineResult.Failed("No card for this word")
        val had = card(plain.key, plain.word)?.card
        if (had != null && !gone(had)) {
            if (m.sentence.isNotBlank()) {
                val picture = m.image?.let { bytes -> runCatching { imageName(now).also { writeFile(it, bytes) } }.onFailure { android.util.Log.w("kumahon", "kumapie picture: $it") }.getOrNull() }
                addContext(plain.key, plain.word, m, picture, now)
            }
            return MineResult.Added(had.id, fresh = false)
        }
        val image = m.image?.let { bytes -> imageName(now).also { writeFile(it, bytes) } }
        val w = (if (image == null) plain else KumapieWire.card(m, meaning, image, now)!!)
            .let { if (had != null) it.copy(modified = maxOf(now, had.modified + 1)) else it }
        insert(w)
        val id = card(w.key, w.word)?.card?.id ?: throw IllegalStateException("kumapie lost card ${w.key}")
        addContext(w.key, w.word, m, image, now)
        count()
        chimahon.ocr.KumapieColours.clear()
        return MineResult.Added(id, fresh = true)
    }

    fun addContext(key: String, word: String, m: MineCard, image: String?, time: Long): Boolean {
        if (m.sentence.isBlank()) return false
        val c = KumapieWire.context(m, image, time)
        return runCatching {
            context.contentResolver.insert(uri(LocalCards.Provider.CONTEXT), ContentValues().apply { put("key", key); put("word", word); put("context", c.json().toString()) }) != null
        }.onFailure { android.util.Log.w("kumahon", "kumapie context: $it") }.getOrDefault(false)
    }

    fun delete(id: Long, now: Long = System.currentTimeMillis()): Boolean? {
        val current = byId(id)?.card ?: return false
        if (gone(current)) return null
        insert(deleted(CardWire.of(current) ?: return false, now))
        chimahon.ocr.KumapieColours.clear()
        return true
    }
}
