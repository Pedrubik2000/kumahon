package kumahon.desktop

import chimahon.anilist.SeriesLinker
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class DesktopSettingsTest {
    @TempDir lateinit var dir: File

    private fun entry(v: Any?, t: Long) = JSONObject().put("v", v ?: JSONObject.NULL).put("t", t).put("by", "tab")

    private fun answer(vararg e: Pair<String, JSONObject>) = JSONObject().put("settings", JSONObject().also { o -> e.forEach { o.put(it.first, it.second) } })

    @Test fun readingSurvivesBothSyncPaths() {
        val a = DesktopSettings(File(dir, "one"), { "a" }) { 100 }
        val b = DesktopSettings(File(dir, "two"), { "b" }) { 200 }
        a.reading.mode(7, true)
        a.reading.position(7, "Ch. 221 · p. 4")
        val full = JSONObject()
        a.put(full)
        b.take(full)
        assertEquals(true, b.reading.title(7).chapters)
        assertEquals("Ch. 221 · p. 4", b.reading.title(7).position)
        b.reading.mode(7, false)
        a.takePart(b.part())
        a.take(full)
        assertEquals(false, DesktopSettings(File(dir, "one"), { "a" }).reading.title(7).chapters)
        assertEquals(200L, a.part().getJSONObject("kumahon.read1.7.mode").getLong("t"))
    }

    @Test fun pageOrderAndDamage() {
        val names = listOf("a", "b", "c")
        fun pages(damage: String? = null) = Pages(names, { names[it].toByteArray() }, damage)
        assertEquals("17dbe7e10452e11c0b561e0af017e5de6506539776bf24c2c75fd07d4beba62e", pages().proof(2))
        assertNull(pages("cut short: 3 pages").proof(2))
        assertNull(pages("damaged page 2").proof(2))
        assertEquals(pages().proof(2), pages("damaged page 3").proof(2))
        assertNull(Pages(names + "a", { byteArrayOf(1) }).proof(2))
    }

    @Test fun theTwoSharedKeysArriveAndAreReadBack(): Unit {
        val s = DesktopSettings(dir, { "pc" })
        assertEquals(setOf("rd_token", "anilist_token"), s.take(answer("shared.rd_token" to entry("rd", 5), "shared.anilist_token" to entry("al", 5))))
        assertEquals("rd", s.realDebridToken)
        assertEquals("al", s.anilistToken)
        assertEquals("rd", DesktopSettings(dir, { "pc" }).realDebridToken)
    }

    @Test fun anUnreadableSettingsFileSendsAndTakesNothing(): Unit {
        val s = DesktopSettings(dir, { "pc" })
        s.take(answer("shared.rd_token" to entry("rd", 5)))
        File(dir, "settings.json").writeText("{\"rd_tok")
        val req = JSONObject()
        s.put(req)
        assertFalse(req.has("settings"))
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException::class.java) {
            s.take(answer("shared.anilist_token" to entry("al", 9)))
        }
        assertEquals("{\"rd_tok", File(dir, "settings.json").readText())
    }

    @Test fun failedHomeWriteCanBeReplayed() {
        val settings = DesktopSettings(dir, { "pc" })
        val answer = answer("kumahon.home_shared.tab" to entry("{}", 9))
        val blocked = File(dir, "home-shared.json.part")
        check(blocked.mkdir())
        org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException::class.java) { settings.take(answer) }
        assertEquals(0, settings.home.size)
        check(blocked.delete())
        settings.take(answer)
        assertEquals(1, DesktopSettings(dir, { "pc" }).home.size)
    }

    @Test fun kumahonOnlyKeysAreIgnoredOnThePc(): Unit {
        val s = DesktopSettings(dir, { "pc" })
        assertEquals(emptySet<String>(), s.take(answer("kumahon.anki_deck" to entry("D", 5), "kumapie.dict_order" to entry("[]", 5))))
        assertFalse(File(dir, "settings.json").exists())
        val req = JSONObject()
        s.put(req)
        assertEquals(0, req.getJSONObject("settings").length())
    }

    @Test fun aPauseSetOnTheTabletReachesThePcWhichNeverSendsIt(): Unit {
        val s = DesktopSettings(dir, { "pc" })
        val part = chimahon.settings.SharedHome.encode(chimahon.settings.SharedHome.Part(locks = mapOf(7L to 900L), total = mapOf(8L to 4)))
        s.take(answer("kumahon.home_shared.tab" to entry(part, 5)))
        assertEquals(mapOf(7L to 900L), chimahon.settings.SharedHome.locks(s.home, 100))
        assertEquals(emptyMap<Long, Long>(), chimahon.settings.SharedHome.locks(s.home, 900))
        assertEquals(mapOf(7L to 900L), chimahon.settings.SharedHome.locks(DesktopSettings(dir, { "pc" }).home, 100))
        s.take(answer("shared.rd_token" to entry("rd", 6)))
        assertEquals(mapOf(8L to 4), chimahon.settings.SharedHome.total(s.home))
        assertEquals(setOf("shared.rd_token"), s.part().keySet())
    }

    @Test fun anOlderValueDoesNotOverwriteAndANullKeepsTheToken(): Unit {
        val s = DesktopSettings(dir, { "pc" })
        s.take(answer("shared.anilist_token" to entry("new", 9)))
        assertEquals(emptySet<String>(), s.take(answer("shared.anilist_token" to entry("old", 3))))
        assertEquals("new", s.anilistToken)
        s.take(answer("shared.anilist_token" to entry(null, 10)))
        assertEquals("new", s.anilistToken)
    }

    @Test fun aBlankOrNullRealDebridKeyNeverErasesASetOne(): Unit {
        val s = DesktopSettings(dir, { "pc" })
        s.take(answer("shared.rd_token" to entry("key", 5)))
        assertEquals(emptySet<String>(), s.take(answer("shared.rd_token" to entry("", 9))))
        assertEquals(emptySet<String>(), s.take(answer("shared.rd_token" to entry(null, 10))))
        assertEquals("key", s.realDebridToken)
        assertEquals(setOf("rd_token"), s.take(answer("shared.rd_token" to entry("key2", 11))))
        assertEquals("key2", s.realDebridToken)
    }

    @Test fun loggingOutOnlyHidesTheTokenHereAndDoesNotSyncADeletion(): Unit {
        val s = DesktopSettings(dir, { "pc" })
        s.take(answer("shared.anilist_token" to entry("tok", 5)))
        s.logOutHere()
        assertNull(s.anilistToken)
        val req = JSONObject()
        s.put(req)
        assertEquals("tok", s.values()!!["anilist_token"])
        s.setAnilistToken("fresh")
        assertEquals("fresh", s.anilistToken)
    }

    @Test fun whatWasReceivedGoesBackOutUnchanged(): Unit {
        val s = DesktopSettings(dir, { "pc" })
        s.take(answer("shared.rd_token" to entry("rd", 5)))
        val req = JSONObject()
        s.put(req)
        assertEquals("rd", req.getJSONObject("settings").getJSONObject("shared.rd_token").getString("v"))
        assertEquals(5L, req.getJSONObject("settings").getJSONObject("shared.rd_token").getLong("t"))
    }

    @Test fun aLoginHereSignalsOnceAndAnArrivingValueDoesNot(): Unit {
        val s = DesktopSettings(dir, { "pc" })
        var fired = 0
        s.changed = { fired++ }
        s.takePart(answer("shared.rd_token" to entry("rd", 5)).getJSONObject("settings"))
        assertEquals(0, fired)
        s.setAnilistToken("al")
        assertEquals(1, fired)
    }

    @Test fun theQuickExchangeSendsALoginAndTakesTheHubsAnswer(): Unit {
        val s = DesktopSettings(dir, { "pc" })
        s.setAnilistToken("al")
        var sent: JSONObject? = null
        var claim: String? = null
        val ok = kumahub.settings.QuickSettings.exchange("hub:1", "pc", null, { claim = it }, s::part, { s.takePart(it) }) { body ->
            sent = JSONObject(String(body, Charsets.UTF_8))
            answer("shared.rd_token" to entry("rd", 5)).put("seq", JSONObject().put("epoch", "e").put("top", 3)).toString().toByteArray(Charsets.UTF_8)
        }
        assertEquals(true, ok)
        assertEquals("al", sent!!.getJSONObject("settings").getJSONObject("shared.anilist_token").getString("v"))
        assertFalse(sent!!.has("events"))
        assertEquals("rd", s.realDebridToken)
        assertEquals("hub:1", JSONObject(claim!!).getString("hub"))
    }

    @Test fun anUnreadableSettingsFileMakesTheQuickExchangeFailQuietly(): Unit {
        val s = DesktopSettings(dir, { "pc" })
        File(dir, "settings.json").writeText("{\"rd_tok")
        var posted = false
        assertFalse(kumahub.settings.QuickSettings.exchange("hub:1", "pc", null, {}, s::part, { s.takePart(it) }) { posted = true; null })
        assertFalse(posted)
    }

    @Test fun onlyExactTitlesAreWrittenToLinksAndOthersStayUnlinked(): Unit = runBlocking {
        val links = File(dir, "links.json")
        links.writeText(JSONObject().put("Mine", 9).toString())
        val asked = mutableListOf<String>()
        val filler = LinkFiller(links, SeriesLinker { q ->
            asked += q
            if (q == "Hanako") listOf(SeriesLinker.Found(101, listOf("Hanako"))) else listOf(SeriesLinker.Found(5, listOf("Something else")))
        })
        assertEquals(1, filler.fill(listOf("Mine", "Hanako", "Unknown")))
        val o = JSONObject(links.readText())
        assertEquals(101L, o.getLong("Hanako"))
        assertEquals(9L, o.getLong("Mine"))
        assertFalse(o.has("Unknown"))
        assertEquals(listOf("Hanako", "Unknown"), asked)
        assertEquals(0, filler.fill(listOf("Mine", "Hanako", "Unknown")))
        assertEquals(2, asked.size)
    }

    @Test fun aHandLinkMadeWhileSearchingIsKept(): Unit = runBlocking {
        val links = File(dir, "links.json")
        val filler = LinkFiller(links, SeriesLinker { q ->
            linkSeries(links, "A", 77)
            listOf(SeriesLinker.Found(5, listOf(q)))
        })
        filler.fill(listOf("A", "B"))
        val o = JSONObject(links.readText())
        assertEquals(77L, o.getLong("A"))
        assertEquals(5L, o.getLong("B"))
    }

    @Test fun aFailedSearchStopsAndIsTriedAgainNextTime(): Unit = runBlocking {
        val links = File(dir, "links.json")
        var offline = true
        val filler = LinkFiller(links, SeriesLinker { if (offline) error("offline") else listOf(SeriesLinker.Found(3, listOf("A"))) })
        assertEquals(0, filler.fill(listOf("A")))
        assertFalse(links.exists())
        offline = false
        assertEquals(1, filler.fill(listOf("A")))
        assertEquals(3L, JSONObject(links.readText()).getLong("A"))
    }
}
