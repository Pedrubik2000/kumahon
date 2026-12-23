package chimahon.settings

import kumahub.settings.QuickSettings
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class SettingsRetryTest {
    @TempDir lateinit var root: File

    @Test fun retryOnlyFailedKeysAfterRestart() {
        val file = File(root, "settings.json")
        fun open() = KumahonSettings.sync(KumahonSettings.ANDROID, file, { "tab" })
        fun entry(v: Any) = JSONObject().put("v", v).put("t", 10).put("by", "pc")
        val part = JSONObject().put("shared.rd_token", entry("one")).put("shared.anilist_token", entry("two"))
        val home = SharedHome.key("pc")
        var cache = mapOf(home to "old")
        part.put("kumahon.$home", entry("new"))
        val answer = JSONObject().put("settings", part).put("seq", JSONObject().put("epoch", "test").put("top", 9))
        var cursor: String? = null
        val ok = QuickSettings.exchange("hub", "tab", null, { cursor = it }, { JSONObject() }, {
            KumahonSettings.receive(open(), it, cache, { cache = KumahonSettings.recordedHome(file) }) { changes ->
                check(changes.size == 3)
                KumahonSettings.WriteResult(setOf("anilist_token"))
            }
        }) { answer.toString().toByteArray() }
        assertEquals(false, ok)
        assertEquals(null, cursor)
        assertEquals("new", cache[home])
        val values = cache + ("rd_token" to "one")
        assertEquals(10L, open().outgoing(values).getJSONObject("kumahon.$home").getLong("t"))
        assertEquals("one", open().recorded("rd_token"))
        assertEquals(null, open().recorded("anilist_token"))
        val saved = KumahonSettings.receive(open(), part, values) {
            assertEquals(setOf("anilist_token"), it.keys)
            KumahonSettings.WriteResult(emptySet())
        }
        assertEquals(setOf("anilist_token"), saved)
        assertEquals("two", open().recorded("anilist_token"))
    }

    @Test fun ignoredNullDoesNotBlockSync() {
        val sync = KumahonSettings.sync(KumahonSettings.ANDROID, File(root, "s"), { "tab" })
        val part = JSONObject().put("kumahon.anki_deck", JSONObject().put("v", JSONObject.NULL).put("t", 1))
        val saved = KumahonSettings.receive(sync, part, mapOf("anki_deck" to "mine")) {
            KumahonSettings.WriteResult(emptySet(), it.keys)
        }
        assertEquals(emptySet<String>(), saved)
    }
}
