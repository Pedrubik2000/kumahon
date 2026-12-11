package chimahon.lookup

import chimahon.DictionaryStyle
import chimahon.Frequency
import chimahon.FrequencyEntry
import chimahon.GlossaryEntry
import chimahon.LookupResult
import chimahon.LookupResult2
import chimahon.PitchEntry
import chimahon.TermResult
import chimahon.TransformGroup
import org.json.JSONArray
import org.json.JSONObject

object HachidoriJson {
    private fun <T> JSONArray?.rows(f: (JSONObject) -> T): List<T> = (0 until (this?.length() ?: 0)).mapNotNull { this?.optJSONObject(it)?.let(f) }

    fun results(json: String): List<LookupResult> = JSONObject(json).optJSONArray("results").rows { r ->
        val t = r.optJSONObject("term") ?: JSONObject()
        LookupResult(
            matched = r.optString("matched"),
            deinflected = r.optString("deinflected"),
            process = r.optJSONArray("trace").rows { TransformGroup(it.optString("name"), it.optString("description")) }.toTypedArray(),
            term = TermResult(
                expression = t.optString("expression"),
                reading = t.optString("reading"),
                rules = t.optString("rules"),
                glossaries = t.optJSONArray("glossaries").rows { GlossaryEntry(it.optString("dictionary"), it.optString("glossary"), it.optString("definitionTags"), it.optString("termTags")) }.toTypedArray(),
                frequencies = t.optJSONArray("frequencies").rows { e ->
                    FrequencyEntry(e.optString("dictionary"), e.optJSONArray("frequencies").rows { Frequency(it.optInt("value"), it.optString("displayValue")) }.toTypedArray())
                }.toTypedArray(),
                pitches = t.optJSONArray("pitches").rows { e ->
                    PitchEntry(e.optString("dictionary"), e.optJSONArray("pitches").rows { it.optInt("position") }.toIntArray())
                }.toTypedArray(),
            ),
            preprocessorSteps = r.optInt("preprocessorSteps"),
        )
    }

    fun count(json: String): Int = JSONObject(json).optInt("dictionaryCount")

    fun styles(json: String): List<DictionaryStyle> = JSONArray(json).rows { DictionaryStyle(it.optString("dictionary"), it.optString("styles")) }

    fun lookup(json: String, stylesJson: String? = null): LookupResult2 = LookupResult2(results(json), stylesJson?.let(::styles).orEmpty(), emptyMap(), null)
}
