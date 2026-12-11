package chimahon

import org.json.JSONArray
import org.json.JSONObject

object LookupDump {
    fun json(word: String, results: List<LookupResult>): JSONObject = JSONObject().put("word", word).put(
        "results",
        JSONArray(
            results.map { r ->
                JSONObject()
                    .put("matched", r.matched)
                    .put("deinflected", r.deinflected)
                    .put("steps", r.preprocessorSteps)
                    .put("process", JSONArray(r.process.map { it.name }))
                    .put("expression", r.term.expression)
                    .put("reading", r.term.reading)
                    .put("rules", r.term.rules)
                    .put(
                        "glossaries",
                        JSONArray(
                            r.term.glossaries.map {
                                JSONObject().put("dict", it.dictName).put("glossary", it.glossary).put("defTags", it.definitionTags).put("termTags", it.termTags)
                            },
                        ),
                    )
                    .put("freqs", JSONArray(r.term.frequencies.map { f -> JSONObject().put("dict", f.dictName).put("values", JSONArray(f.frequencies.map { "${it.value}:${it.displayValue}" })) }))
                    .put("pitches", JSONArray(r.term.pitches.map { p -> JSONObject().put("dict", p.dictName).put("positions", JSONArray(p.pitchPositions.toList())) }))
            },
        ),
    )
}
