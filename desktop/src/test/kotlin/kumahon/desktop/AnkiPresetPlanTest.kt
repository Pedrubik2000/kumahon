package kumahon.desktop

import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class AnkiPresetPlanTest {
    private fun answer(deck: String = "Japanese Mined", model: String = "🐻 Japanese") =
        JSONObject().put("anki", true).put("deck", deck).put("model", model).put("fields", JSONObject().put("Word", "{expression}").put("Image", "{screenshot}"))

    private fun storage(deck: String, model: String, tags: List<String>, extra: Boolean = false): JSONObject {
        val template = JSONObject().put("id", "default").put("deck", deck).put("model", model).put("tags", JSONArray(tags))
        val templates = JSONArray().put(template)
        if (extra) templates.put(JSONObject().put("id", "kanji").put("deck", "Kanji").put("model", "Kanji").put("tags", JSONArray(listOf("kanji"))))
        return JSONObject().put("options", JSONObject().put("anki", JSONObject().put("deck", deck).put("model", model).put("tags", JSONArray(tags)).put("templates", templates)))
    }

    @Test
    fun `a new Hachidori gets kumapie's template with the PC tags`() {
        val plan = ankiPresetPlan(answer(), null)!!
        assertEquals("Japanese Mined", plan.deck)
        assertEquals("🐻 Japanese", plan.model)
        assertEquals(mapOf("Word" to "{expression}", "Image" to "{screenshot}"), plan.fields)
        assertEquals(listOf("hachidori", "kumapie::pc"), plan.tags)
        assertEquals(plan, ankiPresetPlan(answer(), storage("Default", "", listOf("hachidori"))))
        assertEquals(plan, ankiPresetPlan(answer(), JSONObject()))
    }

    @Test
    fun `a deck he picked is not preset again when kumapie's answer changes`() {
        val his = storage("Kiku", "🐻 Japanese", listOf("hachidori", "kumapie::pc"), extra = true)
        assertNull(ankiPresetPlan(answer("Japanese Mined"), his))
        assertNull(ankiPresetPlan(answer("Kiku"), his))
        assertNull(ankiPresetPlan(answer("Kiku"), storage("Japanese Mined", "🐻 Japanese", listOf("hachidori"))))
    }

    @Test
    fun `another note type is replaced and keeps its tags`() {
        val plan = ankiPresetPlan(answer("Kiku"), storage("Mining", "Lapis", listOf("hachidori", "kumapie::pc", "manga")))!!
        assertEquals("Kiku", plan.deck)
        assertEquals("🐻 Japanese", plan.model)
        assertEquals(listOf("hachidori", "kumapie::pc", "manga"), plan.tags)
        assertEquals(listOf("hachidori", "kumapie::pc"), ankiPresetPlan(answer(), storage("Mining", "Lapis", emptyList()))!!.tags)
    }

    @Test
    fun `an answer without a deck, a note type or fields presets nothing`() {
        assertNull(ankiPresetPlan(JSONObject().put("anki", true), null))
        assertNull(ankiPresetPlan(answer(deck = ""), null))
        assertNull(ankiPresetPlan(answer(model = ""), null))
    }
}
