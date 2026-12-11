package kumahon.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.rememberWindowState
import chimahon.anilist.AniListClient
import chimahon.anilist.SeriesLinker
import chimahon.ocr.LensHttp
import okhttp3.OkHttpClient
import kumahub.srs.FilePeerPrefs
import kumahub.srs.Fsrs6
import kumahub.srs.JdbcSqlDb
import kumahub.srs.PeerSync
import kumahub.srs.Srs
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import java.io.File

/** Proves the shared :kumahon-core links: interval in days after a first "good" rating. */
fun firstGoodInterval(): Int {
    val fsrs = Fsrs6()
    return fsrs.interval(fsrs.next(null, 0, 3).stability)
}

/** One store and one sync per process, in [dir] (`srs\ja.db`, `peer.properties`); [model] = this computer's name. */
class Backend(private val dir: File, model: String, val dict: DictionaryStore = DictionaryStore(File(dir, "hachidori"), HachidoriHost.start(dir), File(dir, "dictionaries"), File(dir, "hachidori/dicts"))) {
    val srs = Srs(JdbcSqlDb(File(dir, "srs/ja.db").also { it.parentFile.mkdirs() }), model)
    val places = PlaceStore(File(dir, "places.json"), File(dir, "links.json"))
    val settings: DesktopSettings = DesktopSettings(dir, { sync.deviceName() }, dictionaries = dict)
    val sync: PeerSync = PeerSync(FilePeerPrefs(File(dir, "peer.properties")), { srs }, model, log = { System.err.println(it) }, body = settings::put, answered = { places.take(it); settings.take(it) })
        .also { it.places = places::send }
    private val filler = LinkFiller(File(dir, "links.json"), SeriesLinker(AniListClient(OkHttpClient(), { settings.anilistToken }, "kumahon-desktop")::searchTitles))

    suspend fun link() {
        if (settings.anilistToken != null) filler.fill(listLibrary(libraryDir(dir)).map { it.name })
    }
}

fun main() {
    val model = System.getenv("COMPUTERNAME")?.ifBlank { null } ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrDefault("PC")
    val data = dataDir(System.getenv("APPDATA"), System.getProperty("user.home"))
    data.mkdirs()
    val lock = java.nio.channels.FileChannel.open(File(data, "kumahon.lock").toPath(), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE).tryLock() ?: return
    Runtime.getRuntime().addShutdownHook(Thread { runCatching { lock.release() } })
    LibArchive.home = data
    File(data, "cache").deleteRecursively()
    val backend = Backend(data, model)
    val kit = OcrKit(LensHttp(OkHttpClient()), backend.dict, backend.srs)
    application {
        val scope = rememberCoroutineScope()
        var closing by remember { mutableStateOf(false) }
        val review = remember { ReviewModel(backend.srs, scope) } // the application's scope outlives every screen
        // a sync may bring cards: read the queue again (only happens while nothing was answered)
        val sync = remember { SyncControl(scope, backend.sync, afterSync = { review.load(); scope.launch(Dispatchers.IO) { runCatching { backend.link() }.onFailure { System.err.println("link: $it") } } }).also { c -> review.onAnswer = { c.later() } } }
        LaunchedEffect(Unit) {
            review.load()
            if (backend.sync.paired()) sync.now()
        }
        val win = rememberWindowState(size = DpSize(1280.dp, 800.dp))
        Window(
            onCloseRequest = {
                if (closing) return@Window
                closing = true
                scope.launch(Dispatchers.IO) {
                    // the blocking sync cannot be cancelled: give it a daemon thread and stop waiting after 10 s
                    backend.places.flush()
                    if (backend.sync.paired()) Thread { backend.sync.sync() }.apply { isDaemon = true; start() }.join(10_000)
                    exitApplication()
                }
            },
            visible = !closing,
            title = "kumahon",
            state = win,
        ) { App(review, backend.sync, { sync.now() }, library = libraryDir(data), cache = File(data, "cache"), isFullscreen = { win.placement == WindowPlacement.Fullscreen }, onFullscreen = { win.placement = if (win.placement == WindowPlacement.Fullscreen) WindowPlacement.Floating else WindowPlacement.Fullscreen }, places = backend.places, placed = sync::later, kit = kit) }
    }
}
