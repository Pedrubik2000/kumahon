package kumahon.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kumahub.srs.FilePeerPrefs
import kumahub.srs.JdbcSqlDb
import kumahub.srs.PeerSync
import kumahub.srs.Srs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Renders the screens offscreen (no window) at 1280x800 into C:\dojo\work\kumahon-desktop\shots. */
class ShotsTest {
    private val out = File("C:/dojo/work/kumahon-desktop/shots").also { it.mkdirs() }

    private fun shot(name: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        val scene = ImageComposeScene(1280, 800, Density(1f), content = content)
        try {
            var image = scene.render(0)
            for (i in 1..5) image = scene.render(i * 100_000_000L) // let effects and state settle
            val bytes = image.encodeToData(EncodedImageFormat.PNG)!!.bytes
            File(out, name).writeBytes(bytes)
            assertTrue(bytes.size > 5_000)
        } finally { scene.close() }
    }

    private fun peer(dir: File, srs: Srs) = PeerSync(FilePeerPrefs(File(dir, "peer.properties")), { srs }, "DESKTOP-TEST")

    @Test fun screens(@TempDir dir: File): Unit = runBlocking {
        val queue = """{"cards":[{"id":1,"key":"k1","word":"約束[やくそく]","sentence":" 約束[やくそく]を 守[まも]る","meaning":"promise","due":5,"stability":3.0,"difficulty":5.0,"lastReview":1000},
            {"id":2,"key":"k2","word":"実行[じっこう]","sentence":"","meaning":"execution","due":null}]}"""
        val srs = Srs(JdbcSqlDb(File(dir, "sync.db")), "DESKTOP-TEST")
        val sync = peer(dir, srs)
        FakeKumapie(File(dir, "a").also { it.mkdirs() }) { path, _ -> 200 to if (path == "/queue") queue else "{}" }.use { k ->
            val review = ReviewModel(k.cards, CoroutineScope(Dispatchers.Unconfined))
            review.load()
            shot("review-front.png") { App(review, sync, { true }) }
            review.show()
            shot("review-answer.png") { App(review, sync, { true }) }
        }
        FakeKumapie(File(dir, "b").also { it.mkdirs() }) { _, _ -> 200 to """{"cards":[]}""" }.use { k ->
            val empty = ReviewModel(k.cards, CoroutineScope(Dispatchers.Unconfined))
            empty.load()
            shot("review-empty.png") { App(empty, sync, { true }) }
            FilePeerPrefs(File(dir, "peer.properties")).apply { put("secret", "abc"); put("hub", "192.168.1.20:47823") }
            val waiting = peer(dir, srs)
            shot("settings.png") { App(empty, waiting, { true }, initialTab = Tab.Settings) }
        }
        val offline = ReviewModel(KumapieCards(File(dir, "no-token")), CoroutineScope(Dispatchers.Unconfined))
        offline.load()
        shot("review-offline.png") { App(offline, sync, { true }) }
        srs.db.close()
    }
}
