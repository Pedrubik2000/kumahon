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
    private fun page(color: Int): ByteArray {
        val image = java.awt.image.BufferedImage(100, 25, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (y in 0 until image.height) for (x in 0 until image.width) image.setRGB(x, y, color)
        val bytes = java.io.ByteArrayOutputStream()
        javax.imageio.ImageIO.write(image, "png", bytes)
        return bytes.toByteArray()
    }

    @Test fun spreadAndScrollRespectIncomingPause(@TempDir dir: File) {
        val client = AniListClient(OkHttpClient(), { null }, "test")
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val green = page(0x00ff00)
        val red = page(0xff0000)
        val pages = Pages(List(81) { "$it.png" }, { if (it == 80) red else green })
        val pace = PcPace(dir, client, { null }, { 7L }, scope)
        val link = PaceLink(pace, 7, 25)
        val remote = chimahon.anilist.ReadingStore(File(dir, "other"))
        val cadence = Cadence(Speed.WEEKLY, java.time.LocalDate.now().plusDays(1).dayOfWeek.value)
        try {
            for (view in listOf(2, SCROLL)) {
                var saved = 79
                val scene = ImageComposeScene(800, 700, Density(1f)) {
                    ReaderView(pages, "Test", "25", {}, {}, initialPage = 79, initialView = view, pace = link, onPage = { saved = it })
                }
                var time = 0L
                fun frame(expectRed: Boolean) {
                    repeat(15) { time += 50_000_000L; scene.render(time); Thread.sleep(30) }
                    time += 50_000_000L
                    val bytes = scene.render(time).encodeToData(EncodedImageFormat.PNG)!!.bytes
                    val image = javax.imageio.ImageIO.read(bytes.inputStream())
                    var greenPixels = 0
                    var redPixels = 0
                    for (x in 0 until image.width step 4) for (y in 0 until image.height step 4) {
                        when (image.getRGB(x, y) and 0xffffff) {
                            0x00ff00 -> greenPixels++
                            0xff0000 -> redPixels++
                        }
                    }
                    File("build/reports/limit-$view-$expectRed.png").apply { parentFile.mkdirs(); writeBytes(bytes) }
                    assertTrue(saved == 79, "Layout moved the saved page to ${saved + 1}")
                    assertTrue(greenPixels > 100, "Missing page 80 in view $view")
                    assertTrue(if (expectRed) redPixels > 100 else redPixels == 0, "View $view, expected page 81 = $expectRed, red pixels $redPixels")
                }
                try {
                    frame(true)
                    val pause = remote.pause(7, Boundary(25, 80, pages.proof(80)), cadence)
                    pace.reading.incoming(remote.outgoing(org.json.JSONObject()))
                    frame(false)
                    remote.undo(7, pause)
                    pace.reading.incoming(remote.outgoing(org.json.JSONObject()))
                    frame(true)
                } finally {
                    scene.close()
                }
            }
        } finally {
            scope.cancel()
        }
    }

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
