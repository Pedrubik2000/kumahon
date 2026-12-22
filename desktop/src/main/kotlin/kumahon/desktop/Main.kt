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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

fun firstGoodInterval(): Int {
    val fsrs = Fsrs6()
    return fsrs.interval(fsrs.next(null, 0, 3).stability)
}

class Backend(private val dir: File, private val model: String, val dict: DictionaryStore = DictionaryStore(File(dir, "hachidori"), HachidoriHost.start(dir), File(dir, "dictionaries"), File(dir, "hachidori/dicts"))) {
    val cards = KumapieCards(File(dir.parentFile, "kumapie/local-token"))
    private val syncStore = Srs(JdbcSqlDb(File(dir, "srs/sync.db").also { it.parentFile.mkdirs() }), model)
    val places = PlaceStore(File(dir, "places.json"), File(dir, "links.json"))
    val readerPrefs = ReaderPrefs(File(dir, "reader.json"))
    val readingLog = ReadingLog(File(dir, "reading-sessions.json"))
    val settings: DesktopSettings = DesktopSettings(dir, { sync.deviceName() })
    private val peerPrefs = FilePeerPrefs(File(dir, "peer.properties")).also {
        if (!File(dir, "read1.json").isFile) {
            it.put(PeerSync.SINCE, null)
            it.put(kumahub.settings.QuickSettings.SINCE, null)
        }
    }
    val sync: PeerSync = PeerSync(peerPrefs, { syncStore }, model, log = { System.err.println(it) },
        body = { settings.put(it); kumahub.stats.ReadingSessions.addTo(it, sync.deviceName(), readingLog.own(sync.deviceName())) },
        answered = { places.take(it); settings.take(it); readingLog.take(kumahub.stats.ReadingSessions.others(it, sync.deviceName()), sync.deviceName()) })
        .also { it.places = places::send }

    fun stopTorrents() {
        fetch.closing = true
        torrents.stopAll()
    }

    private val syncLock = Any()

    fun syncNow(): Boolean = synchronized(syncLock) { chimahon.srs.FollowHub.sync(sync, peerPrefs, cards::mainHub, cards::sibling) }

    fun quickSettings(): Boolean = kumahub.settings.QuickSettings.run(peerPrefs, settings::part, { settings.takePart(it) }, syncLock)

    fun firstSync(): Boolean = syncNow().also { ok ->
        if (!ok) return@also
        val got = kumahub.setup.SettingsPull.pull(peerPrefs, cards::settingsPull)
        if (got is kumahub.setup.SettingsPull.Result.Got) runCatching { settings.take(got.answer) }.onFailure { System.err.println("settings pull in: $it") }
    }
    private val anilist = AniListClient(OkHttpClient(), { settings.anilistToken }, "kumahon-desktop")
    private val filler = LinkFiller(File(dir, "links.json"), SeriesLinker(anilist::searchTitles))
    val pace = PcPace(dir, anilist, { settings.anilistToken }, places::mediaId, CoroutineScope(SupervisorJob() + Dispatchers.IO), { id, v -> lib.raised(id, v) }, settings.reading)
    val lib = LibraryModel(dir, libraryDir(dir), anilist, settings, places, CoroutineScope(SupervisorJob() + Dispatchers.IO), { t -> AniListClient(OkHttpClient(), { t }, "kumahon-desktop").getCurrentUser().third })
    init {
        readingLog.mediaOf = { lib.links[it] }
        readingLog.folderOf = { id -> lib.links.entries.filter { it.value == id }.minOfOrNull { it.key } }
    }
    val covers = CoverCache.http(File(dir, "covers"))
    val discover = DiscoverModel(lib, anilist, CoroutineScope(SupervisorJob() + Dispatchers.IO))
    private val http = OkHttpClient()
    val torrents = TorrsrvHost({ torrsrvExe(dir) }, File(dir, "torrents"), http)
    val fetch = FetchService(dir, libraryDir(dir), http, { settings.realDebridToken }, torrents, CoroutineScope(SupervisorJob() + Dispatchers.IO)) { folder, id ->
        if (lib.links[folder] == null) lib.link(folder, id)
        lib.scan()
    }
    private val sources = SourcesModel(dir, http, CoroutineScope(SupervisorJob() + Dispatchers.IO))
    val releases = ReleasesModel(dir, libraryDir(dir), lib, sources, fetch, CoroutineScope(SupervisorJob() + Dispatchers.IO))
    val titleFetch = TitleFetch(sources, fetch, { !settings.realDebridToken.isNullOrBlank() }, { torrsrvExe(dir) != null }, { lib.links }, releases)

    fun importOld() {
        val old = File(dir, "srs/ja.db")
        val marker = File(dir, "srs/imported-to-kumapie")
        if (!old.isFile || marker.exists()) return
        val srs = Srs(JdbcSqlDb(old), model)
        try { cards.importOld(srs, marker) } finally { srs.db.close() }
    }

    suspend fun link() {
        if (settings.anilistToken != null) filler.fill(listLibrary(libraryDir(dir)).map { it.name })
        lib.scan()
    }
}

fun firstWindowSize(workWidth: Int, workHeight: Int): DpSize = DpSize(minOf(1280, workWidth).dp, minOf(800, workHeight).dp)

fun main() {
    Thread.setDefaultUncaughtExceptionHandler { t, e ->
        System.err.println("uncaught in ${t.name}: ${e.javaClass.name} ${e.message} frames=${e.stackTrace.size} cause=${e.cause}")
        e.printStackTrace()
    }
    val model = System.getenv("KUMAHON_DEVICE")?.ifBlank { null } ?: System.getenv("COMPUTERNAME")?.ifBlank { null } ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrDefault("PC")
    val data = dataDir(System.getenv("APPDATA"), System.getProperty("user.home"))
    data.mkdirs()
    val lock = java.nio.channels.FileChannel.open(File(data, "kumahon.lock").toPath(), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE).tryLock() ?: return
    Runtime.getRuntime().addShutdownHook(Thread { runCatching { lock.release() } })
    LibArchive.home = data
    File(data, "cache").deleteRecursively()
    val backend = Backend(data, model)
    backend.fetch.start()
    backend.releases.start()
    Runtime.getRuntime().addShutdownHook(Thread { runCatching { backend.stopTorrents() } })
    val hd = HdMode(data, hdExtension(), cards = backend.cards) { HachidoriHost.backend(data) }
    val active = ActiveSync(File(data, "active-profile-seen"), backend.dict) { HachidoriHost.backend(data)::call }
    val choice = SyncChoice(File(data, "sync-choice")).also { if (it.value == null && backend.sync.paired()) it.set(SyncChoice.KUMAPIE) }
    val kit = OcrKit(LensHttp(OkHttpClient()), backend.dict, backend.cards, hd, active, FileFlag(File(data, "outline-word-colour")), File(data, "cache/mine"))
    application {
        val scope = rememberCoroutineScope()
        var closing by remember { mutableStateOf(false) }
        val review = remember { ReviewModel(backend.cards, scope, { runCatching { backend.sync.deviceName() }.getOrNull() }, CardSound({ hd.pc.takeIf { hd.on } })) }
        val sync = remember { SyncControl(scope, backend.sync, run = { choice.syncs && backend.syncNow() }, afterSync = { scope.launch(Dispatchers.IO) { runCatching { backend.link() }.onFailure { System.err.println("link: $it") } } }) }
        val front = remember { kumahub.settings.QuickSettings.Gate() }
        val quick = remember { SyncControl(scope, backend.sync, waitMs = kumahub.srs.SyncGate.COALESCE_MS, run = { choice.syncs && backend.quickSettings() }) }
        LaunchedEffect(Unit) {
            backend.settings.changed = quick::later
            launch(Dispatchers.IO) { hd.start() }
            launch(Dispatchers.IO) { active.follow() }
            withContext(Dispatchers.IO) { runCatching { backend.importOld() }.onFailure { System.err.println("import to kumapie: $it") } }
            review.load()
            sync.now()
        }
        val win = rememberWindowState(position = androidx.compose.ui.window.WindowPosition(androidx.compose.ui.Alignment.Center), size = remember { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds.let { firstWindowSize(it.width, it.height) } })
        Window(
            onCloseRequest = {
                if (closing) return@Window
                closing = true
                scope.launch(Dispatchers.IO) {
                    backend.places.flush()
                    awaitWrites()
                    runCatching { backend.stopTorrents() }
                    runCatching { hd.dispose() }
                    runCatching { HachidoriHost.close() }
                    Thread { if (choice.syncs) backend.syncNow() }.apply { isDaemon = true; start() }.join(10_000)
                    exitApplication()
                }
            },
            visible = !closing,
            title = "kumahon",
            icon = remember { Thread.currentThread().contextClassLoader.getResourceAsStream("kumahon.png")?.use { androidx.compose.ui.graphics.painter.BitmapPainter(androidx.compose.ui.res.loadImageBitmap(it)) } },
            state = win,
        ) {
            androidx.compose.runtime.DisposableEffect(Unit) {
                val l = object : java.awt.event.WindowAdapter() {
                    override fun windowGainedFocus(e: java.awt.event.WindowEvent?) {
                        scope.launch(Dispatchers.IO) { active.follow() }
                        scope.launch(Dispatchers.IO) { backend.lib.scan() }
                        if (choice.syncs && front.pass()) scope.launch(Dispatchers.IO) { backend.quickSettings() }
                    }
                }
                window.addWindowFocusListener(l)
                onDispose { window.removeWindowFocusListener(l) }
            }
            App(review, backend.sync, { sync.now() }, initialTab = Tab.Home, cache = File(data, "cache"), isFullscreen = { win.placement == WindowPlacement.Fullscreen }, onFullscreen = { win.placement = if (win.placement == WindowPlacement.Fullscreen) WindowPlacement.Floating else WindowPlacement.Fullscreen }, places = backend.places, placed = sync::later, kit = kit, pace = backend.pace, lib = backend.lib, covers = backend.covers, releases = backend.releases, discover = backend.discover, fetch = backend.fetch, titleFetch = backend.titleFetch, libraryDir = libraryDir(data), choice = choice, kumapieHere = { backend.cards.mainHub() != null }, firstSync = backend::firstSync, readerPrefs = backend.readerPrefs, readingLog = backend.readingLog) }
    }
}
