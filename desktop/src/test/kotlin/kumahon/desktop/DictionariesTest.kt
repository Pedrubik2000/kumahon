package kumahon.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class DictionariesTest {
    @TempDir lateinit var dir: File
    private val out = System.getProperty("kumahon.shots")?.takeIf { it.isNotBlank() }?.let { File(it) }
    private lateinit var root: File
    private var store: DictionaryStore? = null

    @BeforeEach fun setUp() {
        root = File(dir, "dictionaries")
    }

    @AfterEach fun tearDown() {
        store?.close()
    }

    private fun native() {
        assumeTrue(HoshiLoader.available(), "hoshidicts_jni.dll not built")
        HoshiLoader.install(File(System.getProperty("java.io.tmpdir"), "kumahon-native-test"))
    }

    private fun model(): DictionariesModel {
        store?.close()
        store = DictionaryStore(root)
        return DictionariesModel(store!!, CoroutineScope(Dispatchers.Default)) { emptyList() }
    }

    private fun zip(name: String) = File(dir, name).apply { writeBytes(DictionariesTest::class.java.getResourceAsStream("/$name")!!.use { it.readBytes() }) }

    @Test fun importsTheTinyZipAndLooksItUp(): Unit = runBlocking {
        native()
        val m = model()
        assertTrue(m.entries.isEmpty())
        m.importAll(listOf(zip("tiny-yomitan.zip")))
        assertNull(m.importing)
        assertNull(m.error)
        assertEquals(listOf("Tiny"), m.entries.map { it.name })
        assertEquals(listOf("term"), m.entries.single().types)
        assertEquals("食べる", store!!.lookup("食べた").results.first().deinflected)
    }

    @Test fun aBrokenFileSaysWhichOneAndWhyAndKeepsTheRest(): Unit = runBlocking {
        native()
        val m = model()
        val bad = File(dir, "broken.zip").apply { writeText("not a zip") }
        m.importAll(listOf(bad, zip("tiny-yomitan.zip")))
        assertEquals("Could not import broken.zip: it is not a zip file.", m.error)
        assertEquals(listOf("Tiny"), m.entries.map { it.name })
    }

    @Test fun removeNeedsTheConfirmAndDeletesTheFiles(): Unit = runBlocking {
        native()
        val m = model()
        m.importAll(listOf(zip("tiny-yomitan.zip")))
        m.confirm = "Tiny"
        m.remove("Tiny")
        assertNull(m.confirm)
        assertTrue(m.entries.isEmpty())
        assertFalse(File(root, "term/Tiny").exists())
        assertTrue(store!!.lookup("食べた").results.isEmpty())
    }

    @Test fun orderAndOnOffAreSavedAndHonouredByLookupAtOnce(): Unit = runBlocking {
        native()
        val m = model()
        m.importAll(listOf(zip("tiny-yomitan.zip"), zip("tiny2-yomitan.zip")))
        val names = m.entries.map { it.name }
        assertEquals(2, names.size)
        m.move(0, 1)
        assertEquals(names.reversed(), m.entries.map { it.name })
        assertEquals(names.reversed(), DictionaryStore(root).entries().map { it.name })
        val first = names.reversed().first()
        val before = store!!.lookup("食べた").results.size
        m.toggle(first)
        assertFalse(m.entries.first { it.name == first }.enabled)
        assertFalse(first in store!!.list())
        assertEquals(1, DictionaryStore(root).list().size)
        m.toggle(names.reversed().last())
        assertEquals(1, m.entries.count { it.enabled })
        assertTrue(m.entries.first { it.name == names.reversed().last() }.enabled)
        m.toggle(first)
        assertTrue(m.entries.all { it.enabled })
        assertEquals(before, store!!.lookup("食べた").results.size)
    }

    @Test fun theLastEnabledOneCannotBeSwitchedOffAndRemovingItTurnsAnotherOn(): Unit = runBlocking {
        native()
        val m = model()
        m.importAll(listOf(zip("tiny-yomitan.zip"), zip("tiny2-yomitan.zip")))
        val (a, b) = m.entries.map { it.name }
        m.toggle(a)
        assertFalse(m.entries.first { it.name == a }.enabled)
        m.toggle(b)
        assertTrue(m.entries.first { it.name == b }.enabled)
        m.remove(b)
        assertEquals(listOf(a), m.entries.map { it.name })
        assertTrue(m.entries.single().enabled)
        assertEquals(listOf(a), store!!.list())
    }

    @Test fun aMissingOneKeepsItsOnOffAndItsPlace(): Unit = runBlocking {
        File(root, "term/A").mkdirs()
        File(root, "term/B").mkdirs()
        File(root, "order.json").writeText("{\"dictionaryOrder\":[\"A\",\"Gone\",\"B\"],\"disabled\":[\"Gone\"]}")
        val m = model()
        m.toggle("B")
        assertEquals(listOf("A", "Gone", "B"), m.entries.map { it.name })
        assertFalse(m.entries.first { it.name == "Gone" }.enabled)
        m.move(0, 99)
        assertEquals(listOf("Gone", "B", "A"), m.entries.map { it.name })
        assertTrue(m.entries.first { it.name == "Gone" }.missing)
        assertFalse(m.entries.first { it.name == "Gone" }.enabled)
        m.move(0, 1)
        assertEquals(listOf("Gone", "B", "A"), m.entries.map { it.name })
        val reread = DictionaryStore(root).entries()
        assertEquals(listOf("Gone", "B", "A"), reread.map { it.name })
        assertEquals(listOf(false, false, true), reread.map { it.enabled })
    }

    @Test fun twoAddsAtOnceOpenOneChooser(): Unit = runBlocking {
        val latch = java.util.concurrent.CountDownLatch(1)
        var picks = 0
        store = DictionaryStore(root)
        val m = DictionariesModel(store!!, CoroutineScope(Dispatchers.Default)) { picks++; latch.await(); emptyList() }
        m.add()
        Thread.sleep(200)
        m.add()
        Thread.sleep(200)
        assertTrue(m.busy)
        latch.countDown()
        Thread.sleep(300)
        assertEquals(1, picks)
        assertFalse(m.busy)
    }

    private fun fake(vararg d: Pair<String, List<String>>) {
        for ((n, types) in d) for (t in types) File(root, "$t/$n").mkdirs()
        File(root, "order.json").writeText("""{"dictionaryOrder":${d.map { "\"${it.first}\"" } + "\"Gone dictionary\""},"disabled":[]}""")
    }

    private fun shot(m: DictionariesModel, name: String) {
        val scene = ImageComposeScene(1280, 800, Density(1f)) { DictionariesScreen(m) }
        try {
            var img = scene.render(0)
            for (i in 1..12) { Thread.sleep(60); img = scene.render(i * 60_000_000L) }
            out?.let { it.mkdirs(); File(it, name).writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes) }
        } finally { scene.close() }
    }

    @Test fun emptyStateAndRenders() {
        val m = model()
        assertTrue(m.entries.isEmpty())
        shot(m, "pc-dict-empty.png")
    }

    @Test fun listImportingAndErrorRender() {
        fake("JMdict (English)" to listOf("term"), "Jitendex" to listOf("term"), "Innocent Corpus" to listOf("frequency"), "NHK Accent" to listOf("pitch"), "KANJIDIC" to listOf("kanji"), "Sankoku 8" to listOf("term", "frequency"))
        File(root, "order.json").writeText("""{"dictionaryOrder":["Jitendex","JMdict (English)","Innocent Corpus","NHK Accent","KANJIDIC","Sankoku 8","Gone dictionary"],"disabled":["KANJIDIC"]}""")
        val m = model()
        assertEquals(7, m.entries.size)
        assertTrue(m.entries.last().missing)
        assertFalse(m.entries.first { it.name == "KANJIDIC" }.enabled)
        shot(m, "pc-dict-list.png")
        m.importing = "JMdict_english_2026.zip"
        shot(m, "pc-dict-importing.png")
        m.importing = null
        m.error = "Could not import notes.zip: it is not a Yomitan dictionary (no index.json)."
        m.confirm = "Sankoku 8"
        shot(m, "pc-dict-error.png")
        assertNotNull(m.error)
    }

    private fun threeProfiles() {
        fake("JMdict (English)" to listOf("term"), "Jitendex" to listOf("term"), "NHK Accent" to listOf("pitch"))
        File(root, "order.json").writeText("""{"dictionaryOrder":["JMdict (English)","Jitendex","NHK Accent"],"disabled":[]}""")
        DictionaryStore(root).apply {
            createProfile("aaaaaaaaaaaa", "Novels")
            setProfileState("aaaaaaaaaaaa", listOf("Jitendex", "JMdict (English)", "NHK Accent"), emptySet())
            createProfile("bbbbbbbbbbbb", "Anime")
            setProfileState("bbbbbbbbbbbb", listOf("NHK Accent", "Jitendex", "JMdict (English)"), setOf("JMdict (English)"))
        }
    }

    @Test fun theActiveProfilePersistsAndSwitchingChangesTheLookupOrder(): Unit = runBlocking {
        threeProfiles()
        val m = model()
        assertEquals(listOf("main", "aaaaaaaaaaaa", "bbbbbbbbbbbb"), m.profiles.map { it.first })
        assertEquals("main", m.active)
        assertEquals(listOf("JMdict (English)", "Jitendex", "NHK Accent"), store!!.list())
        m.use("aaaaaaaaaaaa")
        assertEquals("aaaaaaaaaaaa", m.active)
        assertEquals(listOf("Jitendex", "JMdict (English)", "NHK Accent"), store!!.list())
        assertEquals("aaaaaaaaaaaa", DictionaryStore(root).activeId())
        m.use("bbbbbbbbbbbb")
        assertEquals(listOf("NHK Accent", "Jitendex"), store!!.list())
        assertEquals(listOf("NHK Accent", "Jitendex", "JMdict (English)"), m.entries.map { it.name })
        assertEquals("bbbbbbbbbbbb", DictionaryStore(root).activeId())
    }

    @Test fun pickerWithThreeProfilesRenders() {
        threeProfiles()
        val m = model()
        assertEquals(3, m.profiles.size)
        shot(m, "pc-profiles.png")
    }
}
