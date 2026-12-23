package chimahon.srs

import java.io.File
import java.io.IOException
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class FullSettingsRetryTest {
    @Test fun failedSettingsSaveReachesPeerSync(@TempDir dir: File) {
        val places = ReceivedPlaces(File(dir, "places.json"))
        val answer = JSONObject().put("settings", JSONObject().put("version", 2))
        val original = Cards.settingsIn
        var saved = 0
        try {
            Cards.settingsIn = { throw IOException("blocked") }
            assertThrows(IOException::class.java) { Cards.receive(answer, places, "tablet") }
            Cards.settingsIn = { saved = it.getJSONObject("settings").getInt("version") }
            Cards.receive(answer, places, "tablet")
            assertEquals(2, saved)
        } finally {
            Cards.settingsIn = original
        }
    }
}
