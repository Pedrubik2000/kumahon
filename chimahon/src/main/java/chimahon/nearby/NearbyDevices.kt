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
import kumahub.srs.PeerSync
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object NearbyDevices {
    data class Device(val name: String, val address: String, val paired: Boolean)

    private const val SCAN_MS = 3_000L
    private const val REFRESH_MS = 10_000L
    private val secrets = ConcurrentHashMap<String, String>()

    fun paired(): List<String> = NearbyHost.store()?.peers().orEmpty().sorted()

    fun unpair(name: String) { NearbyHost.store()?.removePeer(name) }

    fun found(context: Context, loop: Boolean): Flow<List<Device>> = flow {
        do {
            emit(scan(context))
            if (loop) delay(REFRESH_MS)
        } while (loop)
    }.flowOn(Dispatchers.IO)

    suspend fun reachable(context: Context): List<Device> = withContext(Dispatchers.IO) {
        if (paired().isEmpty()) emptyList() else scan(context).filter { it.paired }
    }

    suspend fun pair(context: Context, device: Device): PeerSync.PairState = withContext(Dispatchers.IO) {
        val store = NearbyHost.store() ?: return@withContext PeerSync.PairState.Failed("This device's server is not running")
        if (device.name in NearbyHost.broken.value) store.removePeer(device.name)
        val state = PeerSync.pairPeer(device.address, store, secrets.getOrPut(device.address) { PeerSync.newSecret() })
        if (state is PeerSync.PairState.Paired) { secrets.remove(device.address); NearbyHost.repaired(device.name) }
        Log.i("kumahon", "Nearby: pairing ${device.name} at ${device.address}: ${state::class.simpleName}")
        if (state is PeerSync.PairState.Failed && "this hub's" in state.why) {
            NearbyHost.rename(context)
            return@withContext PeerSync.PairState.Failed("Both devices are called ${device.name}: this one is now called ${NearbyHost.name(context)}. Try again.")
        }
        state
    }

    fun client(): NearbyClient? = NearbyHost.store()?.let { NearbyClient(it, { m -> Log.i("kumahon", m) }, NearbyHost::refused) }

    private suspend fun scan(context: Context): List<Device> {
        val own = NearbyHost.store()?.hubName.orEmpty()
        val known = paired()
        return NsdScan.scan(context, SCAN_MS, NearbyHost.SERVICE, own)
            .filter { !it.address.startsWith("127.") && !it.address.startsWith("10.0.2.2:") }
            .map { Device(it.name, it.address, it.name in known) }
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
            sending = { device, series, vol, size ->
                Log.i("kumahon", "Nearby: sending vol. $vol of $series to $device")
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
