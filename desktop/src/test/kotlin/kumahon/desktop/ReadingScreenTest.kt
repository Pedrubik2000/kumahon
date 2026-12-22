package kumahon.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import chimahon.anilist.AniListClient
import chimahon.anilist.AniListLibraryEntry
import chimahon.anilist.Boundary
import chimahon.anilist.Cadence
import chimahon.anilist.Speed
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import okhttp3.OkHttpClient
import org.jetbrains.skia.EncodedImageFormat
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class ReadingScreenTest {
    @Test fun offlineChapterTitle(@TempDir dir: File) {
        val client = AniListClient(OkHttpClient(), { null }, "test")
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val settings = DesktopSettings(dir, { "pc" })
        val places = PlaceStore(File(dir, "places"), File(dir, "links"))
        val model = LibraryModel(dir, dir, client, settings, places, scope, { "" })
        val pace = PcPace(dir, client, { null }, { 7L }, scope, reading = settings.reading)
        val t = PcTitle(AniListLibraryEntry(7, "CURRENT", native = "ダンダダン", progress = 220), null, null)
        settings.reading.mode(7, true)
        settings.reading.position(7, "Ch. 221 · p. 4")
        settings.reading.pause(7, Boundary(chapter = "220"), Cadence(Speed.WEEKLY, 2))
        val scene = ImageComposeScene(900, 520, Density(1f)) {
            TitleScreen(t, model, null, pace, {}) { _, _ -> error("Unexpected volume open") }
        }
        try {
            scene.render(0)
            val png = scene.render(100_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
            assertTrue(png.size > 5000)
            File("build/reports/reading-title.png").apply { parentFile.mkdirs(); writeBytes(png) }
        } finally {
            scene.close()
            scope.cancel()
        }
    }
}
