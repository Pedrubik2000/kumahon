package kumahon.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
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
    @Test fun manualPaceSwitch(@TempDir dir: File) {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val client = AniListClient(OkHttpClient(), { null }, "test")
        val pace = PcPace(dir, client, { null }, { 7L }, scope)
        try {
            for (entry in listOf(AniListLibraryEntry(7, "CURRENT", mediaStatus = "FINISHED"), AniListLibraryEntry(8, "CURRENT", mediaStatus = "HIATUS"), AniListLibraryEntry(9, "CURRENT", mediaStatus = "RELEASING"))) {
                val key = entry.mediaId
                if (key == 7L) pace.engine.update(key) { it.copy(cadence = Cadence(Speed.BIWEEKLY, 5), magazine = "Young Animal") }
                val edit = androidx.compose.runtime.mutableStateOf<chimahon.anilist.PaceState?>(null)
                val scene = ImageComposeScene(600, 520, Density(1f)) {
                    androidx.compose.foundation.layout.Box {
                        PaceSection(entry, pace) { edit.value = it }
                        edit.value?.let { initial ->
                            CadenceDialog(initial, { pace.engine.setCadence(key, it, initial.needsSetup) }) { edit.value = null }
                        }
                    }
                }
                try {
                    var time = 0L
                    fun frame(name: String) {
                        repeat(3) { time += 100; scene.render(time * 1_000_000) }
                        val png = scene.render(time * 1_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes
                        File("build/reports/pace-$key-$name.png").apply { parentFile.mkdirs(); writeBytes(png) }
                    }
                    fun click(x: Float, y: Float) {
                        val p = Offset(x, y)
                        scene.sendPointerEvent(PointerEventType.Move, p, timeMillis = time)
                        scene.sendPointerEvent(PointerEventType.Press, p, buttons = PointerButtons(isPrimaryPressed = true), timeMillis = time + 10)
                        scene.sendPointerEvent(PointerEventType.Release, p, timeMillis = time + 20)
                    }
                    frame("before")
                    if (key == 9L) {
                        click(572f, 54f)
                        frame("suggested")
                        val accepted = chimahon.anilist.ReadingStore(dir.resolve("read1.json")).title(key)
                        assertTrue(accepted.enabled == true && accepted.cadence?.intervalDays == 7)
                        click(572f, 54f)
                        frame("off")
                        assertTrue(pace.reading.title(key).enabled == false)
                        continue
                    }
                    fun setup() = if (key == 8L) click(155f, 66f) else click(572f, 54f)
                    setup()
                    frame("edit")
                    assertTrue(edit.value?.needsSetup == true)
                    assertTrue(pace.reading.title(key).enabled != true)
                    val saveY = if (key == 7L) 357f else 315f
                    click(400f, saveY)
                    frame("cancel")
                    assertTrue(edit.value == null && pace.reading.title(key).enabled != true)
                    setup()
                    frame("reopen")
                    if (key == 7L) click(208f, 300f) else click(189f, 257f)
                    frame("choice")
                    click(195f, saveY)
                    frame("saved")
                    val saved = chimahon.anilist.ReadingStore(dir.resolve("read1.json")).title(key)
                    assertTrue(edit.value == null && saved.enabled == true)
                    val expected = if (key == 7L) {
                        val first = chimahon.anilist.PaceLogic.firstReadingDate()
                        Cadence(Speed.BIWEEKLY, 5, chimahon.anilist.PaceLogic.anchorFor(first, 5) + 7)
                    } else Cadence(Speed.WEEKLY, 3)
                    assertTrue(saved.cadence == expected, "Expected $expected but saved ${saved.cadence}")
                } finally {
                    scene.close()
                }
            }
        } finally {
            scope.cancel()
        }
    }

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
