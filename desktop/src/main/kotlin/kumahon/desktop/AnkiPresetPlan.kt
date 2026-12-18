package kumahon.desktop

import org.json.JSONObject

internal data class AnkiPresetPlan(val deck: String, val model: String, val fields: Map<String, String>, val tags: List<String>)

internal val PC_ANKI_TAGS = listOf("hachidori", "kumapie::pc")

internal fun ankiPresetPlan(answer: JSONObject, storage: JSONObject?): AnkiPresetPlan? {
    val deck = answer.optString("deck")
    val model = answer.optString("model")
    val fields = answer.optJSONObject("fields") ?: return null
    if (deck.isEmpty() || model.isEmpty()) return null
    val anki = storage?.optJSONObject("options")?.optJSONObject("anki")
    val template = anki?.optJSONArray("templates")?.optJSONObject(0) ?: anki
    val has = template?.optString("model").orEmpty()
    if (has == model) return null
    val kept = template?.optJSONArray("tags")?.let { t -> (0 until t.length()).map(t::getString) }.orEmpty()
    val tags = if (has.isEmpty() || kept.isEmpty()) PC_ANKI_TAGS else kept
    return AnkiPresetPlan(deck, model, fields.keys().asSequence().associateWith { fields.getString(it) }, tags)
}
