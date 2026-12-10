package chimahon.nearby

import android.content.Context
import android.util.Log
import chimahon.chardict.CharacterDictionary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kumahub.srs.HubScan
import kumahub.srs.PeerSync
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.ConcurrentHashMap

object NearbyDevices {
    data class Device(val name: String, val address: String, val paired: Boolean)

    private const val SCAN_MS = 3_000L
    private const val REFRESH_MS = 10_000L
    private const val SWEEP_EVERY = 6
    private val secrets = ConcurrentHashMap<String, String>()

    fun paired(context: Context): List<String> = NearbyHost.store()?.peers().orEmpty().sorted()

    fun isPaired(context: Context, name: String) = name in paired(context)

    fun unpair(context: Context, name: String) { NearbyHost.store()?.removePeer(name) }

    fun found(context: Context): Flow<List<Device>> = flow {
        var n = 0
        while (true) {
            emit(scan(context, sweep = n++ % SWEEP_EVERY == 0))
            delay(REFRESH_MS)
        }
    }.flowOn(Dispatchers.IO)

    suspend fun reachable(context: Context): List<Device> = withContext(Dispatchers.IO) { scan(context, sweep = true).filter { it.paired } }

    suspend fun pair(context: Context, device: Device): PeerSync.PairState = withContext(Dispatchers.IO) {
        val store = NearbyHost.store() ?: return@withContext PeerSync.PairState.Failed("This device's server is not running")
        val state = PeerSync.pairPeer(device.address, store, secrets.getOrPut(device.address) { PeerSync.newSecret() })
        if (state is PeerSync.PairState.Paired) secrets.remove(device.address)
        Log.i("kumahon", "Nearby: pairing ${device.name} at ${device.address}: ${state::class.simpleName}")
        if (state is PeerSync.PairState.Failed && "this hub's" in state.why) {
            NearbyHost.rename(context)
            return@withContext PeerSync.PairState.Failed("Both devices are called ${device.name}: this one is now called ${NearbyHost.name(context)}. Try again.")
        }
        state
    }

    fun client(): NearbyClient? = NearbyHost.store()?.let { NearbyClient(it) { m -> Log.i("kumahon", m) } }

    private suspend fun scan(context: Context, sweep: Boolean): List<Device> {
        val own = NearbyHost.store()?.hubName.orEmpty()
        val known = paired(context)
        val byName = NsdScan.scan(context, SCAN_MS, NearbyHost.SERVICE, own).map { Device(it.name, it.address, it.name in known) }
        if (byName.isNotEmpty() || !sweep) return byName
        val client = client()
        return sweep().mapNotNull { address ->
            known.firstOrNull { client?.answers(address, it) == true }?.let { Device(it, address, true) }
        }
    }

    private fun sweep(): List<String> {
        val pool = Executors.newFixedThreadPool(64) { r -> Thread(r).apply { isDaemon = true } }
        try {
            return HubScan.candidates(HubScan.localAddresses()).map { ip ->
                pool.submit(Callable { ip.takeIf { runCatching { Socket().use { it.connect(InetSocketAddress(ip, NearbyHost.PORT), 600); true } }.getOrDefault(false) } })
            }.mapNotNull { it.get() }.map { "$it:${NearbyHost.PORT}" }
        } finally { pool.shutdownNow() }
    }

    fun library(
        context: Context,
        titleDir: (Long) -> File?,
        volumeNumber: (String, String) -> Int?,
        titles: (Long) -> List<String>,
    ): NearbyLibrary {
        val app = context.applicationContext
        return NearbyLibrary(
            titleDir = titleDir,
            volumeNumber = volumeNumber,
            chardict = { id -> titles(id).firstNotNullOfOrNull { w -> CharacterDictionary.ownFolder(app, w)?.let { w to it } } },
            chardictOf = { w -> CharacterDictionary.ownFolder(app, w) },
            cache = File(app.cacheDir, "nearby"),
            sent = { device, series, vol, size ->
                val t = NearbyHost.transfers(app)
                val last = t.recent(1).firstOrNull()
                val now = System.currentTimeMillis()
                if (last == null || last.incoming || last.device != device || last.vol != vol || now - last.at > 600_000) {
                    t.end(t.begin(series, vol, device, false, size, now), true, now)
                }
            },
        )
    }
}
