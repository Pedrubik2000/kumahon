package kumahon.desktop

import kumahub.srs.JdbcSqlDb
import kumahub.srs.FilePeerPrefs
import kumahub.srs.PeerSync
import kumahub.srs.Srs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class LogicTest {
    @Volatile private var after = 0

    @Test fun dataDirChoice() {
        assertEquals(File("/u/AppData/Roaming", "kumahon"), dataDir("/u/AppData/Roaming", "/u"))
        assertEquals(File("/home/a", ".kumahon"), dataDir(null, "/home/a"))
        assertEquals(File("/home/a", ".kumahon"), dataDir("  ", "/home/a"))
    }

    @Test fun reviewSession(@TempDir dir: File): Unit = runBlocking {
        val queue = """{"cards":[
            {"id":1,"key":"k1","word":"約束[やくそく]","sentence":"","meaning":"promise","due":5,"stability":3.0,"difficulty":5.0,"lastReview":1000,"contexts":[{"time":1,"title":"Hanako","volume":"v1","page":3,"sentence":"約束を守る","image":null}]},
            {"id":2,"key":"k2","word":"実行[じっこう]","sentence":"","meaning":"execution","due":null,"stability":null,"difficulty":null,"lastReview":null}]}"""
        FakeKumapie(dir) { path, _ -> 200 to if (path == "/queue") queue else """{"ok":true}""" }.use { k ->
            val m = ReviewModel(k.cards, CoroutineScope(Dispatchers.Unconfined))
            m.load()
            assertEquals(2, m.session.queue.size)
            assertEquals(1, m.session.newCount)
            assertEquals(4, m.intervals.size)
            assertEquals("約束を守る", m.faces.single().sentence)
            m.answer(3).join()
            assertEquals(0, m.session.done)
            m.show(); m.answer(1).join()
            assertEquals(2, m.session.queue.size)
            assertEquals(2L, m.card!!.id)
            assertTrue(m.intervals.isEmpty())
            m.show(); m.answer(3).join()
            assertEquals(1, m.session.done)
            val answers = k.calls.filter { it.first == "/answer" }.map { it.second }
            assertEquals(listOf("k1" to 1, "k2" to 3), answers.map { it.getString("key") to it.getInt("rating") })
            assertTrue(answers[0].getLong("id") != answers[1].getLong("id"))
            k.tokenFile.writeText("b".repeat(64))
            m.show(); m.answer(4).join()
            assertTrue(m.offline)
            assertEquals(1, m.session.done)
        }
    }

    @Test fun firstWindowFitsTheWorkArea() {
        assertEquals(androidx.compose.ui.unit.DpSize(androidx.compose.ui.unit.Dp(1280f), androidx.compose.ui.unit.Dp(800f)), firstWindowSize(2560, 1400))
        assertEquals(androidx.compose.ui.unit.DpSize(androidx.compose.ui.unit.Dp(1280f), androidx.compose.ui.unit.Dp(752f)), firstWindowSize(1280, 752))
        assertEquals(androidx.compose.ui.unit.DpSize(androidx.compose.ui.unit.Dp(1024f), androidx.compose.ui.unit.Dp(728f)), firstWindowSize(1024, 728))
    }

    @Test fun undoTakesBackThisDevicesLastAnswer(@TempDir dir: File): Unit = runBlocking {
        val one = """{"id":1,"key":"k1","word":"約束","due":5,"fields":"{\"Sentence Audio\":\"[audio:s1.ogg]\"}"}"""
        val queue = """{"cards":[$one,{"id":2,"key":"k2","word":"実行","due":5}]}"""
        var undo = 200 to """{"card":$one}"""
        FakeKumapie(dir) { path, _ -> when (path) { "/queue" -> 200 to queue; "/undo" -> undo; else -> 200 to """{"ok":true}""" } }.use { k ->
            val m = ReviewModel(k.cards, CoroutineScope(Dispatchers.Unconfined), { "PC kumahon" })
            m.load()
            assertFalse(m.canUndo)
            assertEquals("s1.ogg", m.sentenceAudio)
            m.show(); m.answer(3).join()
            assertEquals(2L, m.card!!.id)
            assertEquals(null, m.sentenceAudio)
            assertTrue(m.canUndo)
            assertEquals("PC kumahon", k.calls.single { it.first == "/answer" }.second.getString("device"))
            m.undo().join()
            assertEquals(1L, m.card!!.id)
            assertFalse(m.shown)
            assertEquals(0, m.session.done)
            assertEquals("PC kumahon", k.calls.single { it.first == "/undo" }.second.getString("device"))
            assertFalse(m.canUndo)
            m.show(); m.answer(1).join()
            undo = 409 to """{"error":"nothing to undo"}"""
            m.undo().join()
            assertEquals("Nothing to undo.", m.note)
            assertEquals(2L, m.card!!.id)
        }
    }

    @Test fun cardSoundPicksTheSentenceAudioAndTheFirstWordRecording() {
        assertEquals("b.ogg", CardSound.sentenceAudio("""{"Word Audio":"[audio:a.mp3]","Sentence Audio":"[audio:b.ogg]"}"""))
        assertEquals("a.mp3", CardSound.sentenceAudio("""{"Word Audio":"[audio:a.mp3]"}"""))
        assertNull(CardSound.sentenceAudio("""{"Sentence":"約束"}"""))
        assertNull(CardSound.sentenceAudio("not json"))
        assertEquals("audio/ogg", CardSound.mime("x.OGG"))
        assertEquals("audio/mpeg", CardSound.mime("x.mp3"))
        assertEquals("http://h/a.mp3", CardSound.firstUrl("""{"type":"audioSourceList","audioSources":[{"name":"x","url":""},{"url":"http://h/a.mp3"}]}"""))
        assertNull(CardSound.firstUrl("{}"))
        assertTrue(CardSound.playScript("data:audio/ogg;base64,AA'").contains("\"data:audio/ogg;base64,AA'\""))
    }

    @Test fun mediaComesBackAsBytes(@TempDir dir: File): Unit = FakeKumapie(dir) { path, _ -> if (path == "/media") 200 to "OGGS" else 404 to "" }.use { k ->
        assertEquals("OGGS", k.cards.media("s 1.ogg")!!.toString(Charsets.UTF_8))
    }

    @Test fun aDeletedCardIsDroppedAndAFailedQueueIsOffline(@TempDir dir: File): Unit = runBlocking {
        val queue = """{"cards":[{"id":1,"key":"k1","word":"約束","due":5},{"id":2,"key":"k2","word":"実行","due":5}]}"""
        var status = 409
        var served = 0
        FakeKumapie(dir) { path, _ -> if (path == "/queue") 200 to (if (served++ == 0) queue else """{"cards":[]}""") else status to """{"error":"gone"}""" }.use { k ->
            val m = ReviewModel(k.cards, CoroutineScope(Dispatchers.Unconfined))
            m.load()
            m.show(); m.answer(3).join()
            assertEquals(2L, m.card!!.id)
            assertEquals(listOf(2L), m.session.queue)
            status = 404
            m.show(); m.answer(3).join()
            assertTrue(m.offline)
            assertEquals(listOf(2L), m.session.queue)
        }
        FakeKumapie(dir) { _, _ -> 404 to "not kumapie" }.use { k ->
            val m = ReviewModel(k.cards, CoroutineScope(Dispatchers.Unconfined))
            m.load()
            assertTrue(m.offline)
        }
    }

    @Test fun debouncedSyncRunsOnce(@TempDir dir: File) = runBlocking {
        val srs = Srs(JdbcSqlDb(File(dir, "ja.db")), "TEST")
        val prefs = FilePeerPrefs(File(dir, "p.properties"))
        prefs.put(PeerSync.PAIRED, "true"); prefs.put(PeerSync.SECRET, "s")
        prefs.put(PeerSync.HUB, "127.0.0.1:1")
        after = 0
        val control = SyncControl(CoroutineScope(Dispatchers.IO), PeerSync(prefs, { srs }, "TEST"), waitMs = 300) { after++ }
        repeat(5) { control.later(); delay(50) }
        assertEquals(0, after)
        delay(1000)
        assertEquals(1, after)
        srs.db.close()
        Unit
    }

    @Test fun prefsSurviveReopen(@TempDir dir: File) {
        val f = File(dir, "p.properties")
        FilePeerPrefs(f).apply { put("secret", "abc"); put("hub", "1.2.3.4:5") }
        assertEquals("abc", FilePeerPrefs(f).get("secret"))
        assertFalse(File(dir, "p.properties.tmp").exists())
    }

    @Test fun sceneJpegScalesTheLongSideTo1280() {
        val s = org.jetbrains.skia.Surface.makeRasterN32Premul(2560, 1000)
        val png = s.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes
        val out = org.jetbrains.skia.Image.makeFromEncoded(sceneJpeg(png)!!)
        assertEquals(1280 to 500, out.width to out.height)
        assertNull(sceneJpeg(byteArrayOf(1, 2, 3)))
    }

    @Test fun glossaryImagesComeFromTheirOwnDictionaryAndPath() {
        val png = org.jetbrains.skia.Surface.makeRasterN32Premul(4, 4).makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes
        val uri = "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(png)
        val nul = 0.toChar()
        val media = mapOf("Dict${nul}img/a.png" to uri, "Other${nul}img/a.png" to uri, "Dict${nul}img/b.png" to uri)
        val glossary = """[{"type":"structured-content","content":{"tag":"img","path":"img/a.png"}}]"""
        assertEquals(1, glossaryImages("Dict", glossary, media).size)
        assertEquals(0, glossaryImages("None", glossary, media).size)
    }
}
