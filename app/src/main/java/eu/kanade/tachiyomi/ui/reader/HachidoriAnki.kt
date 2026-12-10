package eu.kanade.tachiyomi.ui.reader

import android.content.Context
import android.text.Html
import chimahon.srs.Cards
import chimahon.srs.SyncTrigger
import kumahub.srs.Srs
import org.json.JSONArray
import org.json.JSONObject

class HachidoriAnki(context: Context) {
    private val app = context.applicationContext
    private val srs get() = Cards.store(app)

    fun answer(request: JSONObject): JSONObject = runCatching {
        JSONObject().put("result", run(request.getString("action"), request.optJSONObject("params") ?: JSONObject())).put("error", JSONObject.NULL)
    }.getOrElse { JSONObject().put("result", JSONObject.NULL).put("error", it.message ?: it.toString()) }

    private fun run(action: String, p: JSONObject): Any = when (action) {
        "version" -> VERSION
        "requestPermission" -> JSONObject().put("permission", "granted").put("requireApikey", false).put("version", VERSION)
        "deckNames", "modelNames" -> JSONArray(listOf(NAME))
        "deckNamesAndIds", "modelNamesAndIds" -> JSONObject().put(NAME, 1L)
        "modelFieldNames" -> JSONArray(FIELDS).also { require(p.getString("modelName") == NAME) { "model was not found: ${p.getString("modelName")}" } }
        "findNotes" -> JSONArray(find(p.getString("query")).map { it.note }.distinct())
        "findCards" -> JSONArray(find(p.getString("query")).map { it.id })
        "notesInfo" -> JSONArray(srs.cards(ids(p, "notes")).groupBy { it.note }.map { (note, cards) -> noteInfo(note, cards) })
        "cardsInfo" -> JSONArray(srs.cardsById(ids(p, "cards")).map(::cardInfo))
        "canAddNotes" -> JSONArray(list(p, "notes").map { problem(it) == null })
        "canAddNotesWithErrorDetail" -> JSONArray(list(p, "notes").map { n ->
            problem(n)?.let { JSONObject().put("canAdd", false).put("error", it) } ?: JSONObject().put("canAdd", true)
        })
        "addNote" -> p.getJSONObject("note").let { n -> problem(n)?.let(::error); add(fields(n)) }
        "storeMediaFile" -> p.getString("filename")
        "getMediaFilesNames" -> JSONArray()
        "guiBrowse" -> JSONArray(find(p.getString("query")).map { it.id })
        "multi" -> JSONArray(list(p, "actions").map { answer(it) })
        else -> error("unsupported action: $action")
    }

    private fun add(f: Map<String, String>): Long {
        val place = chimahon.ocr.KumapieLink.place
        val word = f["Word"].orEmpty()
        val reading = f["Reading"].orEmpty()
        val (isNew, card) = synchronized(srs.mineLock) {
            (Cards.find(app, word, reading) == null) to Cards.addMined(app, word, reading, f["Sentence"].orEmpty(), f["Meaning"].orEmpty(), place?.first, place?.second)
        }
        if (isNew) com.canopus.chimareader.data.AnkiStatsStorage.addCard(app, "manga")
        SyncTrigger.request(app, "hachidori mine")
        return card.note
    }

    private fun problem(n: JSONObject): String? {
        val f = fields(n)
        return when {
            n.optString("deckName", NAME) != NAME -> "deck was not found: ${n.optString("deckName")}"
            n.optString("modelName", NAME) != NAME -> "model was not found: ${n.optString("modelName")}"
            f["Word"].isNullOrEmpty() -> "cannot create note because it is empty"
            n.optJSONObject("options")?.optBoolean("allowDuplicate") != true && Cards.find(app, f["Word"]!!, f["Reading"].orEmpty()) != null ->
                "cannot create note because it is a duplicate"
            else -> null
        }
    }

    private fun find(query: String): List<Srs.Card> {
        val terms = TOKEN.findAll(query).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }
            .filter { it.isNotEmpty() && it.lowercase() !in setOf("or", "and") }
            .map { t -> t.split(COLON, limit = 2).map(::unescape) }.toList()
        terms.firstOrNull { it.size == 2 && it[0].lowercase() == "nid" }?.let { t -> return srs.cards(t[1].split(',').mapNotNull { it.trim().toLongOrNull() }) }
        val words = terms.mapNotNull { t ->
            when {
                t.size == 2 && t[0].lowercase() == "word" -> t[1]
                t.size == 2 && t[0].lowercase() == "dupe" -> t[1].substringAfter(',')
                t.size == 1 && !t[0].startsWith("-") && t[0].lowercase() != "is" -> t[0]
                else -> null
            }
        }.map(::strip).toSet()
        val ivl = terms.firstNotNullOfOrNull { t -> t.takeIf { it.size == 2 && it[0].startsWith("prop") }?.get(1)?.let { IVL.find(it)?.groupValues?.get(1)?.toDouble() } }
        return srs.cards().filter { c -> (words.isEmpty() || plain(c.word) in words) && (ivl == null || (c.stability ?: 0.0) >= ivl) }
    }

    private fun values(c: Srs.Card) = mapOf(
        "Word" to plain(c.word),
        "Reading" to (runCatching { JSONObject(c.fields).optString("Reading") }.getOrNull() ?: ""),
        "Sentence" to c.sentence,
        "Meaning" to c.meaning,
    )

    private fun fieldsJson(c: Srs.Card) = JSONObject().apply { values(c).entries.forEachIndexed { i, (k, v) -> put(k, JSONObject().put("value", v).put("order", i)) } }

    private fun noteInfo(note: Long, cards: List<Srs.Card>) = JSONObject().put("noteId", note).put("modelName", NAME)
        .put("tags", JSONArray(cards.first().tags.split(' ').filter { it.isNotBlank() })).put("fields", fieldsJson(cards.first()))
        .put("cards", JSONArray(cards.map { it.id }))

    private fun cardInfo(c: Srs.Card) = JSONObject().put("cardId", c.id).put("note", c.note).put("deckName", NAME).put("modelName", NAME)
        .put("due", c.due ?: 0).put("fields", fieldsJson(c))

    private fun fields(n: JSONObject): Map<String, String> = n.getJSONObject("fields").let { f ->
        f.keys().asSequence().associateWith { k -> Html.fromHtml(f.getString(k).replace(IMG, ""), Html.FROM_HTML_MODE_COMPACT).toString().trim() }
    }

    private fun ids(p: JSONObject, key: String) = p.getJSONArray(key).let { a -> (0 until a.length()).map { a.getLong(it) } }
    private fun list(p: JSONObject, key: String) = p.getJSONArray(key).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    private fun strip(v: String) = Html.fromHtml(v, Html.FROM_HTML_MODE_COMPACT).toString().trim()
    private fun unescape(v: String) = v.replace(Regex("""\\(.)"""), "$1")

    companion object {
        const val NAME = "kumahon"
        val FIELDS = listOf("Word", "Reading", "Sentence", "Meaning")
        val PRESET = mapOf("Word" to "{expression}", "Reading" to "{reading}", "Sentence" to "{sentence}", "Meaning" to "{main-definition}")
        private const val VERSION = 6
        private val IMG = Regex("<img[^>]*>", RegexOption.IGNORE_CASE)
        private val TOKEN = Regex(""""((?:\\.|[^"\\])*)"|([^\s()"]+)""")
        private val COLON = Regex("""(?<!\\):""")
        private val IVL = Regex("""ivl>=(\d+)""")
        private val FURIGANA = Regex("""\[[^\]]*]| """)
        fun plain(word: String) = (if ('&' in word) Html.fromHtml(word, Html.FROM_HTML_MODE_COMPACT).toString() else word).replace(FURIGANA, "").trim()
    }
}
