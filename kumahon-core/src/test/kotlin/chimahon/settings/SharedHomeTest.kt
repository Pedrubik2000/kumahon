package chimahon.settings

import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class SharedHomeTest {
    private val now = 1_800_000_000_000L
    private val tablet = SharedHome.Part(locks = mapOf(1L to now + 1000, 2L to now - 1000), max = mapOf(30L to 15), done = setOf(40L), unread = setOf(41L, 42L), total = mapOf(50L to 7))
    private val phone = SharedHome.Part(max = mapOf(30L to 16, 31L to 4))

    @Test fun `a part survives its text`() {
        assertEquals(tablet, SharedHome.decode(SharedHome.encode(tablet)))
        assertEquals(SharedHome.encode(tablet), SharedHome.encode(tablet.copy(unread = setOf(42L, 41L))))
        assertEquals(null, SharedHome.decode("not json"))
        assertEquals(null, SharedHome.decode(null))
    }

    @Test fun `the parts of other devices add up`() {
        assertEquals(mapOf(1L to now + 1000), SharedHome.locks(listOf(tablet, phone), now))
        assertEquals(mapOf(30L to 16, 31L to 4), SharedHome.max(listOf(tablet, phone)))
        assertEquals(setOf(40L), SharedHome.done(listOf(tablet, phone)))
        assertEquals(setOf(41L, 42L), SharedHome.unread(listOf(tablet)))
        assertEquals(mapOf(50L to 7), SharedHome.total(listOf(tablet, phone.copy(total = mapOf(50L to 6)))))
        assertEquals(SharedHome.Part(), SharedHome.decode("{\"locks\":{},\"max\":{},\"done\":[],\"unread\":[]}"))
    }

    private class Device(dir: File, val name: String, var part: SharedHome.Part, clock: () -> Long) {
        val state = File(dir, "$name/settings.json")
        val sync = KumahonSettings.sync(KumahonSettings.ANDROID, state, { name }, clock)
        fun values(): Map<String, Any?> = KumahonSettings.recordedHome(state) + (SharedHome.key(name) to SharedHome.encode(part))
        fun others() = KumahonSettings.recordedHome(state).filterKeys { it != SharedHome.key(name) }.values.mapNotNull(SharedHome::decode)
    }

    private val hub = JSONObject()

    private fun hubTake(out: JSONObject) {
        for (k in out.keys()) {
            val b = out.getJSONObject(k)
            val a = hub.optJSONObject(k)
            if (a == null || b.getLong("t") > a.getLong("t")) hub.put(k, b)
        }
    }

    private fun syncOnce(d: Device) {
        hubTake(d.sync.outgoing(d.values()))
        d.sync.incoming(JSONObject(hub.toString()), d.values()) { emptySet() }
    }

    @Test fun `neither device's part is lost, whoever syncs first`(@TempDir dir: File) {
        var t = now
        val clock = { t++ }
        val a = Device(dir, "SM-T970-0c5220 kumahon", tablet, clock)
        val b = Device(dir, "Pixel 8a-a37edc kumahon", phone, clock)
        syncOnce(a)
        syncOnce(b)
        assertEquals(listOf(tablet), b.others())
        syncOnce(a)
        assertEquals(listOf(phone), a.others())
        a.part = tablet.copy(locks = emptyMap())
        b.part = phone.copy(done = setOf(9L))
        syncOnce(b)
        syncOnce(a)
        syncOnce(b)
        assertEquals(listOf(a.part), b.others())
        assertEquals(listOf(b.part), a.others())
    }

    @Test fun `an unchanged part sends nothing new`(@TempDir dir: File) {
        var t = now
        val a = Device(dir, "A", tablet) { t++ }
        val first = a.sync.outgoing(a.values()).getJSONObject("kumahon." + SharedHome.key("A")).getLong("t")
        val again = a.sync.outgoing(a.values()).getJSONObject("kumahon." + SharedHome.key("A")).getLong("t")
        assertEquals(first, again)
    }

    @Test fun `the desktop app neither sends nor takes the parts`(@TempDir dir: File) {
        val desktop = KumahonSettings.sync(KumahonSettings.DESKTOP, File(dir, "d.json"), { "PC" })
        assertEquals(null, desktop.key("kumahon." + SharedHome.key("A")))
        assertEquals(null, desktop.name(SharedHome.key("A")))
    }
}
