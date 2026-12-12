package eu.kanade.tachiyomi.data.dictionary

import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class OwnedCharsTest {
    private class Fake(var keys: MutableList<String> = mutableListOf(), val answers: MutableMap<String, JSONObject> = mutableMapOf()) : OwnedChars.Store {
        val imported = mutableListOf<String>()
        val removed = mutableListOf<String>()
        override fun keys() = keys.toList()
        override fun import(zip: File, key: String): JSONObject {
            imported += key
            val r = answers[key] ?: JSONObject().put("success", true)
            if (r.optBoolean("success")) { keys.remove(key); keys += key }
            return r
        }
        override fun remove(key: String): Boolean = keys.remove(key).also { removed += key }
    }

    private val lines = mutableListOf<String>()

    private fun logged() {
        lines.clear()
        OwnedChars.sink = { _, l -> lines += l }
    }

    private fun zip(dir: File, title: String): File = File(dir, "z-${title.hashCode()}.zip").apply {
        ZipOutputStream(outputStream()).use { z ->
            z.putNextEntry(ZipEntry("index.json")); z.write("""{"title":"old","format":3}""".toByteArray())
            z.putNextEntry(ZipEntry("term_bank_1.json")); z.write("[]".toByteArray())
        }
    }

    @Test
    fun `each series gets its own key and a readable title that never starts with the hiding prefix`() {
        assertEquals("chars:" + chimahon.chardict.CharacterEntry.workKey("Frieren"), OwnedChars.key("Frieren"))
        assertFalse(OwnedChars.key("A") == OwnedChars.key("B"))
        assertEquals("Frieren · characters", OwnedChars.title(" Frieren "))
        assertFalse(OwnedChars.title("kumapie series characters · al:1").startsWith("kumapie series characters · al:"))
    }

    @Test
    fun `the zip gets the series title and keeps its other entries`(@TempDir dir: File) {
        val out = File(dir, "out.zip")
        OwnedChars.retitle(zip(dir, "x"), "Frieren · characters", out)
        ZipFile(out).use { z ->
            assertEquals("Frieren · characters", JSONObject(z.getInputStream(z.getEntry("index.json")).readBytes().toString(Charsets.UTF_8)).getString("title"))
            assertTrue(z.getEntry("term_bank_1.json") != null)
        }
    }

    @Test
    fun `a rebuild imports under the same key so the store replaces and a refusal is logged not thrown`(@TempDir dir: File) {
        logged()
        val store = Fake(answers = mutableMapOf(OwnedChars.key("Taken") to JSONObject().put("success", false).put("error", "title taken by another dictionary")))
        val z = zip(dir, "a")
        assertTrue(OwnedChars.importOne(store, z, "Frieren"))
        assertTrue(OwnedChars.importOne(store, z, "Frieren"))
        assertEquals(listOf(OwnedChars.key("Frieren")), store.keys)
        assertFalse(OwnedChars.importOne(store, z, "Taken"))
        assertTrue(lines.contains("chardict owned import ${OwnedChars.key("Frieren")} ok"))
        assertTrue(lines.contains("chardict owned import ${OwnedChars.key("Taken")} failed: title taken by another dictionary"))
    }

    @Test
    fun `a series that is gone is removed from the store`() {
        logged()
        val store = Fake(keys = mutableListOf(OwnedChars.key("Gone")))
        assertTrue(OwnedChars.removeOne(store, OwnedChars.key("Gone")))
        assertEquals(emptyList<String>(), store.keys)
        assertTrue(lines.contains("chardict owned remove ${OwnedChars.key("Gone")} ok"))
    }

    @Test
    fun `reconcile re-imports what the store lost, removes stale series and asks for a rebuild when no zip is kept`(@TempDir dir: File) {
        logged()
        val store = Fake(keys = mutableListOf(OwnedChars.key("Stale"), OwnedChars.key("Kept")))
        val z = zip(dir, "k")
        val rebuild = OwnedChars.sync(store, listOf("Kept", "Lost", "NoZip")) { if (it == "Lost") z else null }
        assertEquals(listOf(OwnedChars.key("Stale")), store.removed)
        assertEquals(listOf(OwnedChars.key("Lost")), store.imported)
        assertEquals(listOf("NoZip"), rebuild)
        assertEquals(OwnedChars.Plan(listOf("B"), listOf(OwnedChars.key("Z"))), OwnedChars.plan(listOf(OwnedChars.key("A"), OwnedChars.key("Z")), listOf("A", "B")))
    }
}
