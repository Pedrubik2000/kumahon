package kumahon.desktop

import chimahon.lang.WordOutline
import kumahub.srs.CardWire
import kumahub.srs.Srs
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.time.Duration

class KumapieCards(private val token: File, private val base: String = "http://127.0.0.1:8773", private val http: OkHttpClient = OkHttpClient.Builder().readTimeout(Duration.ofSeconds(20)).callTimeout(Duration.ofSeconds(25)).build()) {
    class Refused(val code: Int, message: String) : IOException(message)

    companion object {
        const val OFFLINE = "Open kumapie to review and mine"
        private val JSON_MIME = "application/json; charset=utf-8".toMediaType()

        fun chunks(items: List<JSONObject>, limit: Int): List<List<JSONObject>> {
            val out = mutableListOf<MutableList<JSONObject>>()
            var size = 0
            for (o in items) {
                val n = o.toString().toByteArray().size + 1
                if (out.isEmpty() || size + n > limit && out.last().isNotEmpty()) { out += mutableListOf<JSONObject>(); size = 0 }
                out.last() += o
                size += n
            }
            return out
        }
    }

    fun version() = call("/version", null)

    private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k).ifEmpty { null }

    fun mainHub(): chimahon.srs.FollowHub.Main? = runCatching { call("/hub", null) }.getOrNull()
        ?.let { o -> o.str("hub")?.let { chimahon.srs.FollowHub.Main(it, o.str("hubApp"), o.str("hubName")) } }

    fun sibling(secret: String): chimahon.srs.FollowHub.Sibling? = runCatching { call("/sibling", JSONObject().put("secret", secret)) }
        .onFailure { System.err.println("kumapie sibling: $it") }.getOrNull()
        ?.let { o -> o.str("name")?.let { chimahon.srs.FollowHub.Sibling(it, o.str("hubName")) } }

    fun queue(now: Long): List<JSONObject>? = call("/queue", JSONObject().put("now", now))?.let { o ->
        val a = o.optJSONArray("cards") ?: JSONArray()
        List(a.length()) { a.getJSONObject(it) }
    }

    fun answer(key: String, word: String, rating: Int, id: Long) =
        call("/answer", JSONObject().put("key", key).put("word", word).put("rating", rating).put("timeMs", id / 1000).put("id", id))

    fun anki(req: JSONObject): JSONObject {
        fun error(why: String?) = JSONObject().put("result", JSONObject.NULL).put("error", why ?: OFFLINE)
        return try { call("/anki", req) ?: error(OFFLINE) }
        catch (e: java.io.InterruptedIOException) { error("kumapie did not answer in time. Check Review before you add the card again.") }
        catch (e: IOException) { error(e.message) }
    }

    fun ankiPreset(): JSONObject? = runCatching { call("/anki-preset", null) }.getOrNull()

    fun mine(card: JSONObject, media: List<String> = emptyList()) = call("/mine", JSONObject().put("card", card).put("media", JSONArray(media)))

    fun outlines(texts: List<String>): List<String?>? {
        val o = try { call("/colours", JSONObject().put("text", texts.joinToString("\n"))) } catch (e: Refused) { null } ?: return null
        val a = o.getJSONArray("rows")
        return WordOutline.perText(texts, List(a.length()) { a.getJSONArray(it).let { r -> Triple(r.getInt(0), r.getInt(1), r.getString(2)) } })
    }

    fun state(word: String, reading: String) = call("/state", JSONObject().put("word", word).put("reading", reading))

    fun addContext(key: String, word: String, context: JSONObject) = call("/addContext", JSONObject().put("key", key).put("word", word).put("context", context))

    fun import(cards: List<JSONObject>, reviews: List<JSONObject>, media: List<String> = emptyList()) =
        call("/import", JSONObject().put("cards", JSONArray(cards)).put("reviews", JSONArray(reviews)).put("media", JSONArray(media)))

    fun importOld(old: Srs, marker: File, mediaDir: File? = null, limit: Int = 1_000_000): Boolean {
        if (marker.exists() || version() == null) return false
        val keys = HashMap<Long, String>()
        val cards = old.cards().mapNotNull { c ->
            CardWire.of(c)?.let { w ->
                keys[c.id] = w.key
                CardWire.json(w).put("contexts", JSONArray(old.contexts(c.id).map { x ->
                    JSONObject().put("time", x.time).put("title", x.title ?: JSONObject.NULL).put("volume", x.volume ?: JSONObject.NULL)
                        .put("page", x.page ?: JSONObject.NULL).put("sentence", x.sentence ?: JSONObject.NULL).put("image", x.image ?: JSONObject.NULL)
                }))
            }
        }
        val rows = old.dump().getJSONArray("revlog")
        val reviews = List(rows.length()) { rows.getJSONObject(it) }.mapNotNull { r ->
            keys[r.getLong("card")]?.let { JSONObject().put("id", r.getLong("id")).put("key", it).put("time", r.getLong("time")).put("ease", r.getInt("rating"))
                .apply { r.optString("device").ifEmpty { null }?.let { d -> put("device", d) } } }
        }
        val media = mediaDir?.let { d -> cards.flatMap { CardWire.media(it) }.toSet().map { File(d, it) }.filter { it.isFile }.map { it.toPath().toRealPath().toString() } }.orEmpty()
        val none = emptyList<JSONObject>()
        val calls = media.chunked(50).map { Triple(none, none, it) } + chunks(cards, limit).map { Triple(it, none, emptyList()) } + chunks(reviews, limit).map { Triple(none, it, emptyList()) }
        val got = IntArray(3)
        for ((c, r, m) in calls) {
            val a = import(c, r, m) ?: return false
            got[0] += a.optInt("cards"); got[1] += a.optInt("reviews"); got[2] += a.optInt("skipped")
        }
        val whole = got[0] == cards.size && got[1] == reviews.size && got[2] == 0
        System.err.println("import to kumapie: sent ${cards.size} cards, ${reviews.size} reviews, ${media.size} media in ${calls.size} calls; kumapie took ${got[0]} cards, ${got[1]} reviews, skipped ${got[2]}" + if (whole) "" else "; incomplete, no marker")
        if (whole) marker.writeText("${System.currentTimeMillis()}\n")
        return whole
    }

    fun settingsPull(device: String, body: ByteArray, sig: String): kumahub.srs.hub.HubServer.Reply? {
        val t = localToken() ?: return null
        val req = Request.Builder().url("$base/settings-pull").header("X-Kumapie-Token", t).header("X-Device", device).header("X-Sig", sig)
            .post(body.toRequestBody(JSON_MIME)).build()
        return runCatching { http.newCall(req).execute().use { kumahub.srs.hub.HubServer.Reply(it.code, it.body.bytes(), it.header("X-Sig")) } }.getOrNull()
    }

    private fun localToken() = token.takeIf { it.isFile }?.readText()?.trim()?.removePrefix("﻿")?.trim()?.ifEmpty { null }

    private fun call(path: String, body: JSONObject?): JSONObject? {
        val t = localToken() ?: return null
        val req = Request.Builder().url(base + path).header("X-Kumapie-Token", t)
            .apply { if (body != null) post(body.toString().toRequestBody(JSON_MIME)) }.build()
        val res = try { http.newCall(req).execute() } catch (e: ConnectException) { return null }
        res.use {
            if (it.code == 401) return null
            val text = it.body.string()
            if (!it.isSuccessful) throw Refused(it.code, "kumapie $path ${it.code}: $text")
            return JSONObject(text)
        }
    }
}
