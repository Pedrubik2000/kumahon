package chimahon.ocr

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.Log
import chimahon.srs.Cards
import chimahon.srs.KumapieCards
import chimahon.srs.SyncTrigger
import kumahub.srs.PeerSync
import kumahub.srs.Srs
import org.json.JSONArray
import org.json.JSONObject

object KumapieLink {
    val PACKAGES = listOf("io.github.pedrubik2000.kumapie.mobile", "io.github.pedrubik2000.kumapie.mobile.debug")

    @Volatile var sentence: String = ""

    @Volatile var place: Pair<String, String>? = null

    private class Where(val title: String, val volume: String?, val page: Int?, val sentence: String)

    private fun whereOf(body: JSONObject): Where? {
        val said = body.optString("sentence").ifBlank { sentence }.trim()
        val title = body.optString("title").ifBlank { place?.first.orEmpty() }
        if (said.isEmpty() || title.isEmpty()) return null
        val volume = body.optString("volume").ifBlank { place?.second.orEmpty() }.ifEmpty { null }
        return Where(title, volume, body.optInt("page", -1).takeIf { it >= 0 }, said)
    }

    private val OWN_ACTIONS = setOf("state", "rate", "undo", "mark")

    fun callOwn(context: Context, bodyJson: String): String = runCatching { own(context, JSONObject(bodyJson), withMarked = true) }
        .onFailure { Log.w("KumapieColours", "own call failed: $it") }.getOrDefault("null")

    private fun pageState(context: Context, body: JSONObject): String? = runCatching {
        body.optString("word").takeIf { it.isNotBlank() }?.let { KumapieColours.colourer(context).state(it, body.optString("text").ifBlank { it }) }
    }.getOrNull()

    fun cardOf(context: Context, word: String, text: String = ""): kumahub.srs.Srs.Card? = runCatching {
        if (word.isBlank()) null else KumapieColours.colourer(context).cardId(word, text.ifBlank { word })?.let { Cards.store(context).card(it) }
    }.getOrNull()

    fun present(context: Context): Boolean = authority(context) != null

    private fun extrasOf(body: JSONObject) = Bundle().apply {
        putString("word", body.optString("word"))
        putString("reading", body.optString("reading"))
        putInt("ease", body.optInt("ease"))
        putLong("ms", body.optLong("ms"))
        putBoolean("known", body.optBoolean("known"))
        putString("text", body.optString("text"))
        body.optJSONObject("rated")?.let { r ->
            val notes = r.getJSONArray("notes")
            putLongArray("notes", LongArray(notes.length()) { notes.getLong(it) })
            putInt("cards", r.getInt("cards"))
            putString("undo", r.getString("undo"))
        }
    }

    private fun wordsCall(context: Context, action: String, body: JSONObject): Bundle? =
        authority(context)?.let { context.contentResolver.call(Uri.parse("content://$it"), action, null, extrasOf(body)) }

    private val popupRetry = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun kumapieOwn(context: Context, k: KumapieCards, action: String, body: JSONObject, withMarked: Boolean): String {
        if (action == "undo") return "{}"
        if (action == "mark") {
            val out = wordsCall(context, "mark", body)?.takeIf { it.containsKey("marked") } ?: return "null"
            KumapieColours.clear()
            return JSONObject().put("marked", out.getBoolean("marked")).toString()
        }
        val row = k.card(body.optString("word"), body.optString("reading"))?.takeUnless { KumapieCards.gone(it.card) }
        if (action == "state") {
            val words = runCatching { wordsCall(context, "state", body) }.getOrNull()
            val out = JSONObject()
            (row?.let { Srs.state(it.card.due) } ?: words?.getString("state"))?.let { out.put("state", it) }
            if (withMarked) out.put("marked", words?.takeIf { it.containsKey("marked") }?.getBoolean("marked") ?: false)
            return if (out.length() == 0) "null" else out.toString()
        }
        if (row == null || k.rate(row, body.optInt("ease"), popupRetry) == 0) return "null"
        KumapieColours.clear()
        val due = k.card(row.key, row.card.word)?.card?.due
        return JSONObject().put("state", Srs.state(due))
            .put("rated", JSONObject().put("notes", JSONArray().put(row.card.id)).put("cards", 1).put("undo", "kumapie")).toString()
    }

    private fun own(context: Context, body: JSONObject, withMarked: Boolean = false): String {
        val action = body.getString("action")
        if (action != "state" && action != "rate" && action != "undo" && action != "mark") return "null"
        KumapieCards.of(context)?.let { return kumapieOwn(context, it, action, body, withMarked) }
        val srs = Cards.store(context)
        if (action == "mark") {
            val word = body.optString("word").takeIf { it.isNotBlank() } ?: return "null"
            val known = body.optBoolean("known")
            srs.mark(word, known)
            if (withMarked) body.optString("text").takeIf { it.isNotBlank() && it != word }?.let { srs.mark(it, known) }
            KumapieColours.clear()
            if (withMarked) SyncTrigger.request(context, "mark") else Cards.later { Cards.sync(context) }
            return JSONObject().put("marked", known).toString()
        }
        val card = Cards.shownCard(context, body.optString("word"), body.optString("reading"), body.optString("text"))
            ?: return if (action == "state" && srs.isKnown(body.optString("word"), body.optString("reading"))) (if (withMarked) """{"state":"k","marked":true}""" else """{"state":"k"}""")
            else if (action == "state" && withMarked && pageState(context, body) in setOf("b", "d")) JSONObject().put("state", pageState(context, body)).put("marked", false).toString()
            else if (action == "state" && withMarked) """{"marked":false}"""
            else "null"
        val out = JSONObject()
        when (action) {
            "state" -> { out.put("state", Srs.state(card.due)); if (withMarked) out.put("marked", srs.isKnown(body.optString("word"), body.optString("reading"))) }
            "rate" -> {
                srs.rate(card.id, body.optInt("ease"), answerMs = body.optLong("ms").takeIf { it > 0 })
                out.put("state", Srs.state(srs.card(card.id)?.due))
                out.put("rated", JSONObject().put("notes", JSONArray().put(card.id)).put("cards", 1).put("undo", card.id.toString()))
                whereOf(body)?.let { Cards.addContext(context, card.id, it.title, it.volume, it.page, it.sentence) }
            }
            "undo" -> {
                val id = body.optJSONObject("rated")?.optString("undo")?.toLongOrNull()
                if (id == card.id && card.lastReview != null) { srs.undo(card.id); out.put("undone", true) }
            }
        }
        if (action != "state") KumapieColours.clear()
        return out.toString()
    }

    fun remoteHub(context: Context): Boolean = runCatching {
        Cards.peer(context).let { it.paired() && !PeerSync.isLocalHub(it.hub()) }
    }.getOrDefault(false)

    fun call(context: Context, bodyJson: String): String = runCatching {
        val body = JSONObject(bodyJson)
        val action = body.getString("action")
        val authority = authority(context)?.takeIf { !(remoteHub(context) && action in OWN_ACTIONS) }
            ?: return@runCatching own(context, body)
        if (action == "sense") {
            val ask = Bundle().apply {
                putString("word", body.optString("word"))
                putString("reading", body.optString("reading"))
                putString("sentence", sentence)
                putBoolean("check", body.optBoolean("check"))
            }
            return@runCatching context.contentResolver.call(Uri.parse("content://$authority"), "sense", null, ask)
                ?.getString("json") ?: "null"
        }
        val out = context.contentResolver.call(Uri.parse("content://$authority"), action, null, extrasOf(body))
            ?: return@runCatching "null"
        if (action != "state") KumapieColours.clear()
        val ownStore = KumapieCards.of(context) == null
        if (ownStore && action == "mark" && out.containsKey("marked") && body.optString("word").isNotBlank()) {
            Cards.store(context).setMarked(body.optString("word"), out.getBoolean("marked"))
            KumapieColours.clear()
            Cards.later { Cards.sync(context) }
        }
        val answer = JSONObject().apply {
            out.getString("state")?.let { put("state", it) }
            if (out.containsKey("marked")) put("marked", out.getBoolean("marked"))
            out.getLongArray("notes")?.let { notes ->
                put("rated", JSONObject().put("notes", JSONArray(notes.toList())).put("cards", out.getInt("cards")).put("undo", out.getString("undo")))
            }
            if (out.containsKey("undone")) put("undone", out.getBoolean("undone"))
        }
        if (ownStore && action == "rate" && (answer.optJSONObject("rated")?.optJSONArray("notes")?.length() ?: 0) > 0) {
            val word = body.optString("word")
            val reading = body.optString("reading")
            val where = whereOf(body)
            Cards.later {
                if (word.isNotBlank()) Cards.addMined(context, word, reading, where?.sentence.orEmpty(), "", where?.title, where?.volume, where?.page)
                Cards.sync(context)
            }
        } else if (ownStore && action == "undo" && answer.optBoolean("undone")) {
            Cards.later { Cards.sync(context) }
        }
        answer.toString()
    }.onFailure { Log.w("KumapieColours", "kumapie call failed: $it") }.getOrDefault("null")

    internal fun authority(context: Context): String? =
        PACKAGES.firstOrNull { context.packageManager.resolveContentProvider("$it.words", 0) != null }?.let { "$it.words" }
}
