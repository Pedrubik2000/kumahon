package kumahon.desktop

import com.sun.net.httpserver.HttpServer
import kumahub.srs.JdbcSqlDb
import kumahub.srs.Srs
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.Collections

class FakeKumapie(dir: File, val token: String = "a".repeat(64), val answer: (String, JSONObject) -> Pair<Int, String> = { _, _ -> 200 to "{}" }) : AutoCloseable {
    val calls: MutableList<Pair<String, JSONObject>> = Collections.synchronizedList(mutableListOf())
    val tokenFile = File(dir, "local-token").also { it.writeText("﻿$token\r\n") }
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { ex ->
            val text = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            val body = if (text.isBlank()) JSONObject() else JSONObject(text)
            val (code, out) = if (ex.requestHeaders.getFirst("X-Kumapie-Token") != token) 401 to """{"error":"token"}"""
            else { calls += ex.requestURI.path to body; answer(ex.requestURI.path, body) }
            val bytes = out.toByteArray()
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        start()
    }
    val cards = KumapieCards(tokenFile, "http://127.0.0.1:${server.address.port}")
    fun paths() = calls.map { it.first }
    override fun close() = server.stop(0)
}

class KumapieCardsTest {
    @Test fun dictionaryRemovalGoesThroughKumapieWhenItSaysItCan(@TempDir dir: File) {
        FakeKumapie(dir) { path, _ -> 200 to if (path == "/version") """{"dictRemove":true}""" else """{"title":"Tiny","id":"x","deleted":true}""" }.use { k ->
            assertEquals(true, k.cards.removesDictionaries())
            assertTrue(k.cards.removeDictionary("Tiny"))
            val call = k.calls.last()
            assertEquals("/dict-remove", call.first)
            assertEquals("Tiny", call.second.getString("title"))
        }
        FakeKumapie(dir) { _, _ -> 200 to "{}" }.use { k -> assertEquals(false, k.cards.removesDictionaries()) }
        FakeKumapie(dir) { path, _ -> if (path == "/version") 200 to """{"dictRemove":true}""" else 500 to "{}" }.use { k -> assertEquals(false, k.cards.removeDictionary("Tiny")) }
        val gone = FakeKumapie(dir).also { it.close() }
        assertEquals(null, gone.cards.removesDictionaries())
        assertEquals(false, gone.cards.removeDictionary("Tiny"))
        assertEquals(false, KumapieCards(File(dir, "no-token")).removesDictionaries())
    }

    @Test fun aNewCardCarriesThePagePictureAsMediaAndContext(@TempDir dir: File): Unit = FakeKumapie(dir) { path, _ ->
        when (path) {
            "/state" -> 200 to """{"exists":false}"""
            "/mine" -> 200 to """{"key":"k9","word":"妖精さん"}"""
            else -> 200 to "{}"
        }
    }.use { k ->
        val pic = File(dir, "kumahon_5.jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        val res = mineToKumapie(k.cards, chimahon.mine.MineCard("妖精さん", "ようせいさん", "ようせいさん", "Hanako", "1", null), "fairy", pic, 7)
        assertTrue(res is chimahon.mine.MineResult.Added)
        val mine = k.calls.first { it.first == "/mine" }.second
        assertEquals(pic.path, mine.getJSONArray("media").getString(0))
        assertTrue(mine.getJSONObject("card").getString("fields").contains("kumahon_5.jpg"))
        assertEquals(pic.path, k.calls.first { it.first == "/addContext" }.second.getJSONObject("context").getString("image"))
    }

    @Test fun sendsTheTokenAndTheAnswerBody(@TempDir dir: File): Unit = FakeKumapie(dir) { _, _ -> 200 to """{"ok":true}""" }.use { k ->
        assertTrue(k.cards.answer("k1", "約束", 3, 1_700_000_000_000_123L)!!.getBoolean("ok"))
        val (path, body) = k.calls.single()
        assertEquals("/answer", path)
        assertEquals("k1", body.getString("key"))
        assertEquals("約束", body.getString("word"))
        assertEquals(3, body.getInt("rating"))
        assertEquals(1_700_000_000_000L, body.getLong("timeMs"))
        assertEquals(1_700_000_000_000_123L, body.getLong("id"))
    }

    @Test fun outlinesJoinThePageAndSplitTheRowsPerBox(@TempDir dir: File): Unit = FakeKumapie(dir) { _, _ -> 200 to """{"rows":[[0,1,"k"],[3,1,"d"]]}""" }.use { k ->
        assertEquals(listOf(null, "d"), k.cards.outlines(listOf("猫が", "犬")))
        assertEquals("/colours" to "猫が\n犬", k.calls.single().let { it.first to it.second.getString("text") })
    }

    @Test fun outlinesWithoutADictionaryAreNone(@TempDir dir: File): Unit = FakeKumapie(dir) { _, _ -> 409 to """{"error":"dict"}""" }.use { k ->
        assertNull(k.cards.outlines(listOf("猫")))
    }

    @Test fun wrongOrMissingTokenIsOffline(@TempDir dir: File): Unit = FakeKumapie(dir).use { k ->
        k.tokenFile.writeText("b".repeat(64))
        assertNull(k.cards.version())
        k.tokenFile.delete()
        assertNull(k.cards.version())
        assertTrue(k.calls.isEmpty())
    }

    @Test fun ankiCallsGoToKumapieAndOfflineAnswersInAnkiConnectShape(@TempDir dir: File) {
        val req = JSONObject().put("action", "addNote").put("version", 6)
        FakeKumapie(dir) { _, _ -> 200 to """{"result":42,"error":null}""" }.use { k ->
            assertEquals(42, k.cards.anki(req).getInt("result"))
            assertEquals("/anki" to "addNote", k.calls.single().let { it.first to it.second.getString("action") })
        }
        FakeKumapie(dir) { _, _ -> 404 to """{"error":"no route"}""" }.use { k ->
            assertTrue(k.cards.anki(req).getString("error").contains("/anki 404"))
        }
        val port = ServerSocket(0, 0, java.net.InetAddress.getByName("127.0.0.1")).use { it.localPort }
        File(dir, "t").writeText("a".repeat(64))
        val off = KumapieCards(File(dir, "t"), "http://127.0.0.1:$port").anki(req)
        assertTrue(off.isNull("result"))
        assertEquals(KumapieCards.OFFLINE, off.getString("error"))
    }

    @Test fun refusedConnectionIsOffline(@TempDir dir: File) {
        val port = ServerSocket(0, 0, java.net.InetAddress.getByName("127.0.0.1")).use { it.localPort }
        File(dir, "t").writeText("a".repeat(64))
        assertNull(KumapieCards(File(dir, "t"), "http://127.0.0.1:$port").queue(0))
    }

    @Test fun chunksStayUnderTheLimit() {
        val items = List(10) { JSONObject().put("n", "x".repeat(90)) }
        val parts = KumapieCards.chunks(items, 250)
        assertEquals(10, parts.sumOf { it.size })
        assertEquals(5, parts.size)
        assertTrue(KumapieCards.chunks(emptyList(), 250).isEmpty())
    }

    @Test fun importSendsEverythingThenWritesTheMarkerOnce(@TempDir dir: File): Unit = FakeKumapie(dir) { path, b ->
        200 to if (path == "/import") JSONObject().put("cards", b.getJSONArray("cards").length()).put("reviews", b.getJSONArray("reviews").length()).put("skipped", 0).toString() else "{}"
    }.use { k ->
        val media = File(dir, "media").also { it.mkdirs() }
        val srs = Srs(JdbcSqlDb(File(dir, "ja.db")), "TEST")
        val pics = (0 until 60).map { "p$it.webp" }
        for ((i, w) in listOf("約束[やくそく]", "実行[じっこう]", "勉強[べんきょう]").withIndex()) {
            val c = srs.addCard(w, "s$i", "m$i", null, null, null, JSONObject().put("Reading", w.substringAfter('[').dropLast(1)).put("Pic", pics.joinToString("") { """<img src="$it">""" }).toString(), now = 1000L + i)
            srs.addContext(c.id, "Hanako", "v1", 3, "sentence $i", null)
            srs.rate(c.id, 3)
        }
        pics.dropLast(1).forEach { File(media, it).writeText("x") }
        val marker = File(dir, "imported")
        assertTrue(k.cards.importOld(srs, marker, media, limit = 1))
        val imports = k.calls.filter { it.first == "/import" }.map { it.second }
        assertEquals(listOf(50, 9), imports.map { it.getJSONArray("media").length() }.filter { it > 0 })
        assertTrue(imports.flatMap { b -> List(b.getJSONArray("media").length()) { b.getJSONArray("media").getString(it) } }.all { File(it).isAbsolute && File(it).isFile })
        assertEquals(3, imports.sumOf { it.getJSONArray("cards").length() })
        assertEquals(3, imports.sumOf { it.getJSONArray("reviews").length() })
        assertEquals(2 + 3 + 3, imports.size)
        val firstReview = imports.indexOfFirst { it.getJSONArray("reviews").length() > 0 }
        assertTrue(imports.drop(firstReview).all { it.getJSONArray("cards").length() == 0 })
        val card = imports.first { it.getJSONArray("cards").length() > 0 }.getJSONArray("cards").getJSONObject(0)
        assertEquals("sentence 0", card.getJSONArray("contexts").getJSONObject(0).getString("sentence"))
        assertEquals("TEST", imports.first { it.getJSONArray("reviews").length() > 0 }.getJSONArray("reviews").getJSONObject(0).getString("device"))
        assertTrue(marker.exists())
        val before = k.calls.size
        assertFalse(k.cards.importOld(srs, marker, media))
        assertEquals(before, k.calls.size)
        srs.db.close()
    }

    @Test fun anErrorLeavesNoMarker(@TempDir dir: File): Unit = FakeKumapie(dir) { path, _ -> if (path == "/import") 500 to """{"error":"x"}""" else 200 to "{}" }.use { k ->
        val srs = Srs(JdbcSqlDb(File(dir, "ja.db")), "TEST")
        srs.addCard("約束[やくそく]", "", "m", null, null, null, JSONObject().put("Reading", "やくそく").toString())
        val marker = File(dir, "imported")
        assertTrue(runCatching { k.cards.importOld(srs, marker) }.isFailure)
        assertFalse(marker.exists())
        srs.db.close()
    }

    @Test fun droppedCardsOrSkippedReviewsLeaveNoMarker(@TempDir dir: File): Unit {
        val srs = Srs(JdbcSqlDb(File(dir, "ja.db")), "TEST")
        val c = srs.addCard("約束[やくそく]", "", "m", null, null, null, JSONObject().put("Reading", "やくそく").toString())
        srs.rate(c.id, 3)
        val marker = File(dir, "imported")
        val answers = listOf(
            """{"cards":0,"reviews":0,"skipped":0}""" to """{"cards":0,"reviews":0,"skipped":1}""",
            """{"cards":1,"reviews":0,"skipped":0}""" to """{"cards":0,"reviews":0,"skipped":1}""",
            """{"cards":1,"reviews":0,"skipped":0}""" to """{"cards":0,"reviews":1,"skipped":0}""",
        )
        for ((i, a) in answers.withIndex()) FakeKumapie(File(dir, "k$i").also { it.mkdirs() }) { path, b ->
            200 to if (path != "/import") "{}" else if (b.getJSONArray("cards").length() > 0) a.first else a.second
        }.use { k -> assertEquals(i == 2, k.cards.importOld(srs, marker)); assertEquals(i == 2, marker.exists()) }
        srs.db.close()
    }
}
