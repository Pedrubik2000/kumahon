package kumahon.desktop

import kumahub.srs.PeerSync
import kumahub.srs.SyncProtocol
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class PlaceStoreTest {
    private val series = "地縛少年 花子くん"
    private val at = 1_700_000_000_000L
    private var clock = at

    private fun store(dir: File) = PlaceStore(File(dir, "places.json"), File(dir, "links.json")) { clock }

    private fun hub(device: String, key: String, vol: Double, page: Int, pages: Int?, whenMs: Long) =
        JSONObject().put(device, JSONObject().put("read", JSONObject().put(key, SyncProtocol.readPlace(vol, page, pages, whenMs))))

    private fun answer(progress: JSONObject) = JSONObject().put("progress", progress)

    @Test fun volumeNumbersAsTheTabletReadsThem(): Unit {
        assertEquals(1.0, volumeOf(series, "第01巻"), 0.0)
        assertEquals(4.0, volumeOf(series, "第04巻 w"), 0.0)
        assertEquals(3.0, volumeOf("Frieren", "Vol. 03"), 0.0)
        assertEquals(2.0, volumeOf("Frieren", "Vol. 02 b"), 0.0)
        assertEquals(4.0, volumeOf("Alice", "Alice Vol.1 Ch.4: Misrepresentation"), 0.0)
        assertEquals(7.5, volumeOf("X", "X 7.5"), 0.0)
        assertEquals(-1.0, volumeOf("X", "Cover"), 0.0)
    }

    @Test fun fractionalVolumesAreFloatsLikeTheTabletsChapterNumber(@TempDir dir: File): Unit {
        assertEquals(3.0999999046325684, volumeOf("X", "X 3.1"), 0.0)
        assertEquals(3.1f.toDouble(), volumeOf("X", "X 3a"), 0.0)
        assertEquals(3.99f.toDouble(), volumeOf("Series", "Series 3 extra"), 0.0)
        assertEquals(3.98f.toDouble(), volumeOf("Series", "Series 3 omake"), 0.0)
        val s = store(dir)
        assertTrue(s.record("X", "X 3.1", 4, 20, null))
        assertEquals(3.0999999046325684, s.send().first.getValue("t:x").getDouble("vol"), 0.0)
        assertEquals(4, s.resume("X", "X 3a", 20))
        s.take(answer(hub("Tab", "t:x", 3.1f.toDouble(), 9, null, at + 10)))
        assertEquals(9, s.resume("X", "X 3.1", 20))
    }

    @Test fun theNewestPlaceOfThisVolumeWinsEvenWhenAnotherVolumeIsNewer(@TempDir dir: File): Unit {
        val s = store(dir)
        s.record(series, "第04巻", 6, 50, null)
        s.take(answer(hub("Tab", "t:地縛少年花子くん", 5.0, 30, null, at + 9000)))
        assertEquals(6, s.resume(series, "第04巻", 50))
        assertEquals(30, s.resume(series, "第05巻", 50))
    }

    @Test fun theFlushHookRecordsThePendingPlace(@TempDir dir: File): Unit {
        val s = store(dir)
        s.flush = { s.record(series, "第01巻", 8, 50, null) }
        s.flush()
        assertEquals(8, s.send().first.getValue("t:地縛少年花子くん").getInt("page"))
    }

    @Test fun theRealFileNameGivesTheTabletsKeyAndVolume(@TempDir dir: File): Unit {
        val file = File(File(dir, series).also { it.mkdirs() }, "第01巻.rar").also { it.writeBytes(byteArrayOf(1)) }
        val s = store(dir)
        assertEquals("第01巻", volumeLabel(file))
        assertEquals("t:地縛少年花子くん", s.key(series))
        assertTrue(s.record(series, volumeLabel(file), 11, 180, null))
        val place = s.send().first.getValue("t:地縛少年花子くん")
        assertEquals(1.0, place.getDouble("vol"), 0.0)
        assertEquals(11, place.getInt("page"))
        assertEquals(180, place.getInt("pages"))
        assertEquals(at, place.getLong("at"))
        assertEquals(emptyMap<String, JSONObject>(), s.send().second)
    }

    @Test fun anAniListLinkGivesTheAlKey(@TempDir dir: File): Unit {
        File(dir, "links.json").writeText(JSONObject().put(series, 123456).toString(), Charsets.UTF_8)
        val s = store(dir)
        assertEquals("al:123456", s.key(series))
        assertEquals("t:other", s.key("Other"))
        assertTrue(s.record(series, "第02巻", 0, 10, null))
        assertEquals(setOf("al:123456"), s.send().first.keys)
    }

    @Test fun aDamagedVolumeNeverSends(@TempDir dir: File): Unit {
        val s = store(dir)
        assertFalse(s.record(series, "第01巻", 5, 20, "cut short: 20 pages"))
        assertEquals(emptyMap<String, JSONObject>(), s.send().first)
        assertFalse(File(dir, "places.json").exists())
    }

    @Test fun noNumberOrBadPageIsNoPlace(@TempDir dir: File): Unit {
        val s = store(dir)
        assertFalse(s.record(series, "Cover", 1, 20, null))
        assertFalse(s.record(series, "第01巻", 20, 20, null))
        assertFalse(s.record(series, "第01巻", -1, 20, null))
        assertFalse(s.record("!!!", "第01巻", 1, 20, null))
        assertEquals(emptyMap<String, JSONObject>(), s.send().first)
    }

    @Test fun placesSurviveARestartAndOnlyTheLatestVolumeStays(@TempDir dir: File): Unit {
        store(dir).apply { record(series, "第01巻", 5, 20, null); clock += 1000; record(series, "第02巻", 7, 30, null) }
        val again = store(dir)
        val p = again.send().first.getValue("t:地縛少年花子くん")
        assertEquals(2.0, p.getDouble("vol"), 0.0)
        assertEquals(7, p.getInt("page"))
        assertEquals(7, again.resume(series, "第02巻", 30))
        assertEquals(0, again.resume(series, "第01巻", 20))
    }

    @Test fun aNewerPlaceFromTheHubIsApplied(@TempDir dir: File): Unit {
        val s = store(dir)
        s.record(series, "第01巻", 3, 100, null)
        s.take(answer(hub("kumahon Tab S7", "t:地縛少年花子くん", 1.0, 40, null, at + 5000)))
        assertEquals(40, s.resume(series, "第01巻", 100))
    }

    @Test fun anOlderPlaceFromTheHubLoses(@TempDir dir: File): Unit {
        val s = store(dir)
        s.record(series, "第01巻", 3, 100, null)
        s.take(answer(hub("kumahon Tab S7", "t:地縛少年花子くん", 1.0, 40, null, at - 5000)))
        assertEquals(3, s.resume(series, "第01巻", 100))
    }

    @Test fun anotherVolumeIsNotApplied(@TempDir dir: File): Unit {
        val s = store(dir)
        s.take(answer(hub("Tab", "t:地縛少年花子くん", 2.0, 40, null, at)))
        assertEquals(0, s.resume(series, "第01巻", 100))
        assertEquals(40, s.resume(series, "第02巻", 100))
    }

    @Test fun aDifferentLengthIsNotApplied(@TempDir dir: File): Unit {
        val s = store(dir)
        s.take(answer(hub("Tab", "t:地縛少年花子くん", 1.0, 40, 180, at)))
        assertEquals(0, s.resume(series, "第01巻", 179))
        assertEquals(40, s.resume(series, "第01巻", 180))
    }

    @Test fun aPageBeyondTheEndIsNotApplied(@TempDir dir: File): Unit {
        val s = store(dir)
        s.take(answer(hub("Tab", "t:地縛少年花子くん", 1.0, 99, null, at)))
        assertEquals(0, s.resume(series, "第01巻", 50))
    }

    @Test fun aHubAnswerWithoutProgressKeepsWhatWeHad(@TempDir dir: File): Unit {
        val s = store(dir)
        s.take(answer(hub("Tab", "t:地縛少年花子くん", 1.0, 40, null, at)))
        s.take(JSONObject())
        assertEquals(40, s.resume(series, "第01巻", 100))
    }

    @Test fun peerSyncAsksTheStoreForPlacesAndGivesItTheAnswer(@TempDir dir: File): Unit {
        val s = store(dir)
        s.record(series, "第01巻", 9, 50, null)
        val p = PeerSync(kumahub.srs.FilePeerPrefs(File(dir, "peer.properties")), { error("no store") }, "PC", answered = s::take)
        p.places = s::send
        assertEquals(setOf("t:地縛少年花子くん"), p.places!!.invoke().first.keys)
        assertNull(p.places!!.invoke().second.keys.firstOrNull())
    }
}
