package kumahon.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.unit.Density
import chimahon.GlossaryEntry
import chimahon.LookupResult
import chimahon.LookupResult2
import chimahon.TermResult
import chimahon.lookup.LookupSource
import chimahon.ocr.OcrFile
import chimahon.ocr.OcrFileStorage
import chimahon.ocr.OcrLineGeometry
import chimahon.ocr.OcrPageData
import chimahon.ocr.OcrTextBlock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kumahub.srs.WordKey
import org.json.JSONObject
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Surface
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class PcReadOcrTest {
    private val bg = CoroutineScope(Dispatchers.Default)
    private val out = System.getProperty("kumahon.shots")?.takeIf { it.isNotBlank() }?.let { File(it) }

    private val vertical = OcrTextBlock(
        0.6f, 0.2f, 0.7f, 0.5f, listOf("今日は晴れです", "本当に"), vertical = true,
        lineGeometries = listOf(OcrLineGeometry(0.64f, 0.2f, 0.7f, 0.5f), OcrLineGeometry(0.6f, 0.2f, 0.64f, 0.4f)),
    )

    private val rect = Rect(100f, 0f, 500f, 600f)

    private fun at(nx: Float, ny: Float) = Offset(rect.left + nx * rect.width, rect.top + ny * rect.height)

    @Test
    fun hitOnTextLooksUpFromTheCharacterOn() {
        val h = hitOcr(listOf(vertical), rect, at(0.67f, 0.2f + 0.3f * 2.5f / 7f))!!
        assertEquals("は晴れです本当に", h.text)
        assertEquals("今日は晴れです本当に", h.sentence)
        assertEquals(2, h.offset)
        val second = hitOcr(listOf(vertical), rect, at(0.62f, 0.21f))!!
        assertEquals("本当に", second.text)
        assertEquals(7, second.offset)
    }

    @Test
    fun hitOffTextIsNull() {
        assertNull(hitOcr(listOf(vertical), rect, at(0.3f, 0.3f)))
        assertNull(hitOcr(emptyList(), rect, at(0.65f, 0.3f)))
    }

    @Test
    fun punctuationDoesNotStartALookup() {
        val b = OcrTextBlock(0.1f, 0.1f, 0.5f, 0.2f, listOf("「あ」"), lineGeometries = listOf(OcrLineGeometry(0.1f, 0.1f, 0.5f, 0.2f)))
        assertNull(hitOcr(listOf(b), rect, at(0.11f, 0.15f)))
        assertEquals("あ」".takeWhile { it != '」' }, hitOcr(listOf(b), rect, at(0.25f, 0.15f))!!.text)
    }

    @Test
    fun pagesFitTheBoxLikeTheImagesAreDrawn() {
        val one = pageRects(Size(1000f, 500f), listOf(Size(200f, 400f)))[0]!!
        assertEquals(375f, one.left, 0.01f)
        assertEquals(250f, one.width, 0.01f)
        val two = pageRects(Size(1000f, 500f), listOf(Size(200f, 400f), Size(200f, 400f)))
        assertEquals(500f, two[0]!!.right, 0.01f)
        assertEquals(500f, two[1]!!.left, 0.01f)
    }

    private val box = Size(1000f, 700f)
    private val pop = Size(300f, 200f)

    private fun overlaps(a: Rect, at: Offset) = a.overlaps(Rect(at, pop))

    @Test
    fun popupSitsBelowTheWordAndFlipsAtTheEdges() {
        val word = Rect(100f, 100f, 140f, 130f)
        val below = placePopup(word, pop, box)
        assertEquals(word.bottom + 10f, below.y, 0.01f)
        assertEquals(100f, below.x, 0.01f)
        val right = Rect(900f, 100f, 940f, 130f)
        val flipped = placePopup(right, pop, box)
        assertEquals(940f - 300f, flipped.x, 0.01f)
        val low = Rect(100f, 600f, 140f, 640f)
        assertEquals(low.top - 10f - 200f, placePopup(low, pop, box).y, 0.01f)
        for (a in listOf(word, right, low, Rect(960f, 650f, 1000f, 700f), Rect(0f, 0f, 30f, 30f))) {
            val p = placePopup(a, pop, box)
            assertFalse(overlaps(a, p))
            assertTrue(p.x >= 0f && p.y >= 0f && p.x + 300f <= 1000f && p.y + 200f <= 700f)
        }
    }

    @Test
    fun aTallWordGoesBesideItWhenNothingFitsAboveOrBelow() {
        val tall = Rect(400f, 20f, 440f, 690f)
        val p = placePopup(tall, pop, box)
        assertFalse(overlaps(tall, p))
        assertTrue(p.x >= 0f && p.x + 300f <= 1000f)
    }

    @Test
    fun wordSpanFollowsTheMatchedCharacters() {
        val h = hitOcr(listOf(vertical), rect, at(0.67f, 0.2f + 0.3f * 2.5f / 7f))!!
        val s = h.span(2)
        assertEquals(h.line.left, s.left, 0.01f)
        assertEquals(h.line.height / 7f * 2f, s.height, 0.01f)
    }

    private class Memory(var text: String? = null) : OcrFileStorage {
        override fun read() = text
        override fun write(text: String): Boolean { this.text = text; return true }
        override fun delete() { text = null }
    }

    private fun blockOf(t: String) = OcrTextBlock(0.1f, 0.1f, 0.2f, 0.2f, listOf(t))

    @Test
    fun ocrRunsCurrentThenNextAndSavesTheTabletFormat(): Unit = runBlocking {
        val mem = Memory()
        val seen = mutableListOf<String>()
        val ocr = PageOcr(mem, { byteArrayOf(it.toByte()) }, { seen += "p${it[0]}"; listOf(blockOf("t${it[0]}")) }, bg)
        ocr.load()
        ocr.fill(listOf(4, 5, 6))
        assertEquals(listOf("p4", "p5", "p6"), seen)
        val data = OcrFile(mem, Json { ignoreUnknownKeys = true }).load()!!
        assertEquals(setOf(4, 5, 6), data.pages.keys)
        assertEquals(2, data.order)
        assertEquals("t5", data.pages[5]!!.blocks.single().lines.single())
        seen.clear()
        val again = PageOcr(mem, { byteArrayOf(it.toByte()) }, { seen += "p${it[0]}"; listOf(blockOf("x")) }, bg)
        again.load()
        again.fill(listOf(4, 5, 7))
        assertEquals(listOf("p7"), seen)
        assertEquals("t4", again.blocks[4]!!.single().lines.single())
    }

    @Test
    fun hayaiReplacesTheLensTextOnceAndIsKeptByEngine(): Unit = runBlocking {
        val mem = Memory()
        var on = false
        var rereads = 0
        val ocr = PageOcr(mem, { byteArrayOf(it.toByte()) }, { listOf(blockOf("lens${it[0]}")) }, bg,
            reread = { b, blocks -> rereads++; blocks.map { "hayai${b[0]}" } }, rereadOn = { on })
        ocr.load()
        ocr.fill(listOf(1))
        delay(200)
        assertEquals("lens1", ocr.blocks[1]!!.single().lines.single())
        on = true
        ocr.fill(listOf(1, 2))
        withTimeout(5000) { while (ocr.blocks[2]?.single()?.lines?.single() != "hayai2") delay(20) }
        assertEquals("hayai1", ocr.blocks[1]!!.single().lines.single())
        val data = OcrFile(mem, Json { ignoreUnknownKeys = true }).load()!!
        assertEquals(chimahon.ocr.HAYAI_ENGINE, data.pages[2]!!.engine)
        val again = PageOcr(mem, { byteArrayOf(it.toByte()) }, { listOf(blockOf("x")) }, bg,
            reread = { _, blocks -> rereads++; blocks.map { "again" } })
        again.load()
        again.fill(listOf(1, 2))
        delay(200)
        assertEquals(2, rereads)
        assertEquals("hayai2", again.blocks[2]!!.single().lines.single())
    }

    @Test
    fun readingAPageAgainRunsLensAndHayaiAndKeepsLensLines(): Unit = runBlocking {
        val mem = Memory()
        var lens = 0
        var rereads = 0
        val ocr = PageOcr(mem, { byteArrayOf(it.toByte()) }, { lens++; listOf(blockOf("横領して")) }, bg,
            reread = { _, blocks -> rereads++; blocks.map { "横頷して" } })
        mem.text = Json.encodeToString(chimahon.ocr.OcrFileData(mapOf(1 to OcrPageData(listOf(blockOf("横頷して")), "ja", engine = chimahon.ocr.HAYAI_ENGINE)), order = OcrFile.PAGE_ORDER))
        ocr.fill(listOf(1))
        delay(200)
        assertEquals(0, lens)
        assertEquals(0, rereads)
        assertEquals(null, ocr.blocks[1]!!.single().lensLines)
        ocr.readAgain(listOf(1))
        assertFalse(ocr.readingAgain.value)
        assertEquals(1, lens)
        assertEquals(1, rereads)
        assertEquals(listOf("横頷して"), ocr.blocks[1]!!.single().lines)
        assertEquals(listOf("横領して"), ocr.blocks[1]!!.single().lensLines)
        val saved = OcrFile(mem, Json { ignoreUnknownKeys = true }).load()!!.pages[1]!!
        assertEquals(chimahon.ocr.HAYAI_ENGINE, saved.engine)
        assertEquals(listOf("横領して"), saved.blocks.single().lensLines)
    }

    @Test
    fun hayaiWithoutTheServerIsFlaggedUntilARereadWorks(): Unit = runBlocking {
        var up = false
        val ocr = PageOcr(Memory(), { byteArrayOf(it.toByte()) }, { listOf(blockOf("lens${it[0]}")) }, bg,
            reread = { _, blocks -> if (!up) error("connect refused"); blocks.map { "hayai" } })
        ocr.load()
        ocr.fill(listOf(1))
        withTimeout(5000) { while (!ocr.rereadFailing.value) delay(20) }
        assertEquals("lens1", ocr.blocks[1]!!.single().lines.single())
        up = true
        ocr.fill(listOf(1))
        withTimeout(5000) { while (ocr.blocks[1]?.single()?.lines?.single() != "hayai") delay(20) }
        assertFalse(ocr.rereadFailing.value)
    }

    @Test
    fun aFailureStopsQuietlyAndLeavesNothingSaved(): Unit = runBlocking {
        val mem = Memory()
        val ocr = PageOcr(mem, { byteArrayOf(0) }, { error("offline") }, bg)
        ocr.load()
        ocr.fill(listOf(0, 1))
        assertTrue(ocr.blocks.isEmpty())
        assertEquals(OcrFile.EMPTY.pages, OcrFile(mem, Json).load()!!.pages)
        assertNotNull(ocr.failed.value)
    }

    @Test
    fun ocrFileSitsNextToTheVolumeLikeOnTheTablet(@TempDir dir: File) {
        assertEquals(File(dir, "v1.cbz.ocr.json"), ocrFileOf(File(dir, "v1.cbz")))
        val folder = File(dir, "v2").apply { mkdirs() }
        assertEquals(File(folder, ".ocr_cache.json"), ocrFileOf(folder))
        val s = FileOcrStorage(File(dir, "a.cbz.ocr.json"))
        assertNull(s.read())
        assertTrue(s.write("{}"))
        assertEquals("{}", s.read())
        assertFalse(File(dir, "a.cbz.ocr.json.tmp").exists())
    }

    private fun png(w: Int, h: Int): ByteArray {
        val s = Surface.makeRasterN32Premul(w, h)
        s.canvas.clear(0xFFE8E4DC.toInt())
        s.canvas.drawRect(org.jetbrains.skia.Rect.makeXYWH(w * 0.1f, h * 0.1f, w * 0.8f, h * 0.35f), Paint().apply { color = 0xFFFFFFFF.toInt() })
        s.canvas.drawRect(org.jetbrains.skia.Rect.makeXYWH(w * 0.1f, h * 0.55f, w * 0.8f, h * 0.35f), Paint().apply { color = 0xFFD2CCC0.toInt() })
        return s.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
    }

    @Test
    fun pagesBecomeLensImagesLikeOnTheTablet() {
        val one = ocrChunks(png(800, 1200)).single()
        assertEquals(800 to 1200, one.width to one.height)
        assertEquals(800 to 1200, one.image.width to one.image.height)
        val tall = ocrChunks(png(1000, 7000))
        assertEquals(listOf(0, 2904, 5808), tall.map { it.globalY })
        assertEquals(1192, tall.last().height)
        assertTrue(tall.all { it.fullHeight == 7000 && it.image.width <= 1500 && it.image.height <= 1500 })
        assertTrue(one.image.bytes.take(2) == listOf(0xFF.toByte(), 0xD8.toByte()))
    }

    private fun entry(q: String) = LookupResult(
        q.take(3), q.take(3), emptyArray(),
        TermResult(q.take(3), "よみ", "", arrayOf(GlossaryEntry("JMdict", """["a meaning of ${q.take(3)}", "another one"]""", "", "")), emptyArray(), emptyArray()),
        0,
    )

    private inner class Fake(val hits: Boolean = true) : LookupSource {
        val queries = mutableListOf<String>()
        override fun lookup(query: String): LookupResult2 {
            queries += query
            return LookupResult2(if (hits && query.isNotBlank()) listOf(entry(query)) else emptyList(), emptyList(), emptyMap(), null)
        }
        override fun loadMedia(query: String, results: List<LookupResult>) = emptyMap<String, String>()
        override suspend fun checkExisting(expressions: List<String>) = emptySet<String>()
    }

    private fun await(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 8000
        while (!cond()) { check(System.currentTimeMillis() < end) { "timeout: $what" }; Thread.sleep(20) }
    }

    private fun host(dir: File, src: LookupSource = Fake(), cards: KumapieCards = KumapieCards(File(dir, "no-token"))) =
        LookupHost(src, cards, CoroutineScope(Dispatchers.Default), "Hanako", "v1")

    @Test
    fun lookupStackGoesBackOneLevelThenCloses(@TempDir dir: File) {
        val src = Fake()
        val h = host(dir, src)
        val hit = hitOcr(listOf(vertical), rect, at(0.67f, 0.2f + 0.3f * 2.5f / 7f))!!
        h.show(hit)
        await("first frame") { h.session.stack.stack.size == 1 }
        assertEquals("は晴れです本当に", src.queries.first())
        h.word("another one")
        h.word("本当に")
        await("second frame") { h.session.stack.stack.size == 2 }
        h.escape()
        assertEquals(0, h.session.stack.activeIndex)
        assertNotNull(h.open)
        h.escape()
        assertNull(h.open)
    }

    @Test
    fun mineSendsTheCardToKumapieOnceAndSaysSo(@TempDir dir: File) {
        val mined = java.util.concurrent.ConcurrentHashMap<String, JSONObject>()
        FakeKumapie(dir) { path, b ->
            200 to when (path) {
                "/state" -> WordKey.lookupKey(b.getString("word"), b.getString("reading")).let { k -> JSONObject().put("key", k).put("exists", mined.containsKey(k)) }.toString()
                "/mine" -> b.getJSONObject("card").let { mined[it.getString("key")] = it; JSONObject().put("key", it.getString("key")).toString() }
                else -> """{"added":true}"""
            }
        }.use { k ->
            val h = host(dir, cards = k.cards)
            val hit = hitOcr(listOf(vertical), rect, at(0.67f, 0.2f + 0.3f * 2.5f / 7f))!!
            h.show(hit)
            await("frame") { h.session.stack.currentFrame != null }
            val r = h.session.stack.currentFrame!!.results.first()
            h.mine(r)
            await("added") { h.marks[h.keyOf(r)] == LookupHost.ADDED }
            val card = mined.values.single()
            assertEquals("a meaning of は晴れ\nanother one", card.getString("meaning"))
            assertEquals("Hanako", card.getString("show"))
            assertEquals("kumahon", card.getString("tags"))
            assertEquals(card.getLong("created"), card.getLong("modified"))
            val ctx = k.calls.single { it.first == "/addContext" }.second
            assertEquals(card.getString("key"), ctx.getString("key"))
            assertEquals("今日は晴れです本当に", ctx.getJSONObject("context").getString("sentence"))
            val h2 = host(dir, cards = k.cards)
            h2.show(hit)
            await("frame2") { h2.session.stack.currentFrame != null }
            runBlocking { h2.check(h2.session.stack.currentFrame!!.results) }
            assertEquals(LookupHost.IN_CARDS, h2.marks[h2.keyOf(r)])
            assertEquals(1, k.paths().count { it == "/mine" })
        }
    }

    @Test
    fun mineWithoutKumapieSaysSo(@TempDir dir: File) {
        val h = host(dir)
        h.show(hitOcr(listOf(vertical), rect, at(0.67f, 0.2f + 0.3f * 2.5f / 7f))!!)
        await("frame") { h.session.stack.currentFrame != null }
        val r = h.session.stack.currentFrame!!.results.first()
        h.mine(r)
        await("offline") { h.marks[h.keyOf(r)] == KumapieCards.OFFLINE }
    }

    @Test
    fun aCancelledFillKeepsItsRequestAndTheNextFillJoinsIt(): Unit = runBlocking {
        val mem = Memory()
        var calls = 0
        val ocr = PageOcr(mem, { byteArrayOf(0) }, { calls++; delay(300); listOf(blockOf("a")) }, bg)
        val first = launch(Dispatchers.Default) { ocr.fill(listOf(0)) }
        delay(100)
        first.cancelAndJoin()
        ocr.fill(listOf(0))
        assertEquals(1, calls)
        assertEquals("a", ocr.blocks[0]!!.single().lines.single())
        assertEquals(setOf(0), OcrFile(mem, Json).load()!!.pages.keys)
    }

    @Test
    fun twoReadersOfOneVolumeDoNotDropEachOthersPages(): Unit = runBlocking {
        val mem = Memory()
        val a = PageOcr(mem, { byteArrayOf(0) }, { listOf(blockOf("a")) }, bg)
        val b = PageOcr(mem, { byteArrayOf(0) }, { listOf(blockOf("b")) }, bg)
        a.load()
        b.load()
        a.fill(listOf(0))
        b.fill(listOf(1))
        assertEquals(setOf(0, 1), OcrFile(mem, Json).load()!!.pages.keys)
    }

    @Test
    fun wheelInsideThePopupDoesNotTurnThePageAndCloseClearsTheBounds(@TempDir dir: File) {
        val block = OcrTextBlock(0.55f, 0.1f, 0.7f, 0.45f, listOf("ä»Šæ—¥ã�¯æ™´ã‚Œã�§ã�™"), vertical = true, lineGeometries = listOf(OcrLineGeometry(0.55f, 0.1f, 0.7f, 0.45f)))
        val bytes = png(800, 1200)
        val pages = Pages(listOf("1.png", "2.png", "3.png"), { bytes })
        val host = host(dir)
        val ocr = PageOcr(null, { bytes }, { emptyList() }, bg)
        ocr.blocks[0] = listOf(block)
        var seen = 0
        val scene = ImageComposeScene(1280, 800, Density(1f)) { ReaderView(pages, "hanako", "v1", {}, {}, 0, ocr, host) { seen = it } }
        try {
            frames(scene)
            val r = pageRects(Size(1280f, 800f - 56f - 59f), listOf(Size(800f, 1200f)))[0]!!
            click(scene, Offset(r.left + 0.62f * r.width, 56f + r.top + 0.1f * r.height + 1f), t = 1000)
            await("popup") { host.session.stack.currentFrame != null }
            frames(scene, 100)
            val inside = host.bounds!!.center
            scene.sendPointerEvent(PointerEventType.Scroll, inside, scrollDelta = Offset(0f, 3f), timeMillis = 2000)
            frames(scene, 200)
            assertEquals(0, seen)
            assertNotNull(host.open)
            scene.sendPointerEvent(PointerEventType.Scroll, Offset(100f, 300f), scrollDelta = Offset(0f, 3f), timeMillis = 3000)
            frames(scene, 300)
            assertEquals(1, seen)
            assertNull(host.open)
            assertNull(host.bounds)
        } finally { scene.close(); pages.close() }
    }

    @Test
    fun theLastLookupWinsAndCloseClearsTheBounds(@TempDir dir: File) {
        val src = Fake()
        val h = host(dir, src)
        val a = hitOcr(listOf(vertical), rect, at(0.67f, 0.21f))!!
        val b = hitOcr(listOf(vertical), rect, at(0.67f, 0.45f))!!
        repeat(30) { h.show(a); h.show(b) }
        await("frame") { h.session.stack.currentFrame != null }
        Thread.sleep(200)
        assertEquals(b.text.take(3), h.session.stack.currentFrame!!.results.first().matched)
        h.close()
        assertNull(h.bounds)
    }

    private fun shotScene(w: Int, h: Int, pageW: Int, pageH: Int, block: OcrTextBlock, dir: File, src: LookupSource = Fake()): Triple<ImageComposeScene, LookupHost, Pages> {
        val bytes = png(pageW, pageH)
        val pages = Pages(listOf("1.png"), { bytes })
        val host = host(dir, src)
        val ocr = PageOcr(null, { bytes }, { emptyList() }, bg)
        ocr.blocks[0] = listOf(block)
        val scene = ImageComposeScene(w, h, Density(1f)) { ReaderView(pages, "hanako", "v1", {}, {}, 0, ocr, host) }
        return Triple(scene, host, pages)
    }

    private fun frames(scene: ImageComposeScene, from: Int = 0) = (from until from + 25).map { Thread.sleep(40); scene.render(it * 40_000_000L) }.last()

    private fun save(scene: ImageComposeScene, name: String, n: Int = 100) {
        val img = frames(scene, n)
        out?.let { it.mkdirs(); File(it, name).writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes) }
    }

    private fun click(scene: ImageComposeScene, p: Offset, shift: Boolean = false, t: Long = 1) {
        val mods = PointerKeyboardModifiers(isShiftPressed = shift)
        scene.sendPointerEvent(PointerEventType.Move, p, keyboardModifiers = mods, timeMillis = t)
        if (!shift) {
            scene.sendPointerEvent(PointerEventType.Press, p, buttons = PointerButtons(isPrimaryPressed = true), keyboardModifiers = mods, timeMillis = t + 10)
            scene.sendPointerEvent(PointerEventType.Release, p, keyboardModifiers = mods, timeMillis = t + 20)
        }
    }

    @Test
    fun clickOnTextOpensThePopupAndShiftHoverToo(@TempDir dir: File) {
        val block = OcrTextBlock(0.55f, 0.1f, 0.7f, 0.45f, listOf("今日は晴れです"), vertical = true, lineGeometries = listOf(OcrLineGeometry(0.55f, 0.1f, 0.7f, 0.45f)))
        val (scene, host, pages) = shotScene(1280, 800, 800, 1200, block, dir)
        try {
            frames(scene)
            val r = pageRects(Size(1280f, 800f - 56f - 59f), listOf(Size(800f, 1200f)))[0]!!
            val onText = Offset(r.left + 0.62f * r.width, 56f + r.top + 0.1f * r.height + 1f)
            click(scene, Offset(r.left + 0.1f * r.width, 56f + r.top + 0.7f * r.height))
            frames(scene, 200)
            assertNull(host.open)
            scene.sendPointerEvent(PointerEventType.Move, onText, timeMillis = 500)
            frames(scene, 300)
            assertNull(host.open)
            scene.sendPointerEvent(PointerEventType.Move, Offset(onText.x + 1f, onText.y), keyboardModifiers = PointerKeyboardModifiers(isShiftPressed = true), timeMillis = 700)
            await("hover popup") { host.open != null }
            host.close()
            click(scene, onText, t = 1000)
            await("click popup") { host.open != null }
            await("frame") { host.session.stack.currentFrame != null }
            save(scene, "pc-ocr-popup.png")
            host.word("another one")
            host.word("本当に")
            await("2 levels") { host.session.stack.stack.size == 2 }
            save(scene, "pc-ocr-popup-stack2.png", 300)
        } finally { scene.close(); pages.close() }
    }

    @Test
    fun popupFromARealLookupInTheHachidoriEngine(@TempDir dir: File) {
        val store = HdTest.store(File(dir, "hd"))
        store.import(File(dir, "tiny.zip").apply { writeBytes(PcReadOcrTest::class.java.getResourceAsStream("/tiny-yomitan.zip")!!.use { it.readBytes() }) })
        val block = OcrTextBlock(0.55f, 0.1f, 0.7f, 0.45f, listOf("食べさせられなかった"), vertical = true, lineGeometries = listOf(OcrLineGeometry(0.55f, 0.1f, 0.7f, 0.45f)))
        val (scene, host, pages) = shotScene(1280, 800, 800, 1200, block, dir, store)
        try {
            frames(scene)
            val r = pageRects(Size(1280f, 800f - 56f - 59f), listOf(Size(800f, 1200f)))[0]!!
            click(scene, Offset(r.left + 0.62f * r.width, 56f + r.top + 0.1f * r.height + 1f), t = 1000)
            await("popup") { host.session.stack.currentFrame != null }
            assertEquals("食べる", host.session.stack.currentFrame!!.results.first().deinflected)
            save(scene, "pc-engine-popup.png")
        } finally { scene.close(); pages.close() }
    }

    @Test
    fun popupNearTheRightEdge(@TempDir dir: File) {
        val block = OcrTextBlock(0.9f, 0.1f, 0.99f, 0.4f, listOf("今日は晴れです"), vertical = true, lineGeometries = listOf(OcrLineGeometry(0.9f, 0.1f, 0.99f, 0.4f)))
        val (scene, host, pages) = shotScene(1280, 800, 1600, 900, block, dir)
        try {
            frames(scene)
            val r = pageRects(Size(1280f, 800f - 56f - 59f), listOf(Size(1600f, 900f)))[0]!!
            click(scene, Offset(r.left + 0.945f * r.width, 56f + r.top + 0.12f * r.height), t = 1000)
            await("popup") { host.session.stack.currentFrame != null }
            save(scene, "pc-ocr-popup-right-edge.png")
            val b = host.bounds!!
            assertTrue(b.right <= 1280f && b.left >= 0f)
            assertFalse(b.overlaps(host.open!!.span(3)))
        } finally { scene.close(); pages.close() }
    }
}
