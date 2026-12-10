package chimahon.nearby

import android.content.Context
import android.util.Log
import chimahon.chardict.CharacterDictionary
import chimahon.srs.HubHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kumahub.srs.HubScan
import kumahub.srs.PeerSync
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object NearbyDevices {
    data class Device(val name: String, val address: String, val paired: Boolean)

    private const val SERVICE = "_kumapiesync._tcp."
    private const val PREFS = "kumahon_nearby"
    private const val PAIRED = "paired"
    private const val SCAN_MS = 3_000L
    private const val REFRESH_MS = 10_000L
    private const val SWEEP_EVERY = 6
    private val secrets = ConcurrentHashMap<String, String>()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun paired(context: Context): List<String> {
        val store = HubHost.store() ?: return emptyList()
        return prefs(context).getStringSet(PAIRED, emptySet()).orEmpty().filter { store.secretOf(it) != null }.sorted()
    }

    fun isPaired(context: Context, name: String) = name in paired(context)

    fun remember(context: Context, name: String) {
        prefs(context).edit().putStringSet(PAIRED, prefs(context).getStringSet(PAIRED, emptySet()).orEmpty() + name).apply()
    }

    fun unpair(context: Context, name: String) {
        prefs(context).edit().putStringSet(PAIRED, prefs(context).getStringSet(PAIRED, emptySet()).orEmpty() - name).apply()
    }

    fun found(context: Context): Flow<List<Device>> = flow {
        var n = 0
        while (true) {
            emit(scan(context, sweep = n++ % SWEEP_EVERY == 0))
            delay(REFRESH_MS)
        }
    }.flowOn(Dispatchers.IO)

    suspend fun reachable(context: Context): List<Device> = withContext(Dispatchers.IO) { scan(context, sweep = true).filter { it.paired } }

    suspend fun pair(context: Context, device: Device): PeerSync.PairState = withContext(Dispatchers.IO) {
        val store = HubHost.store() ?: return@withContext PeerSync.PairState.Failed("This device's server is not running")
        val state = PeerSync.pairPeer(device.address, store, secrets.getOrPut(device.address) { PeerSync.newSecret() })
        if (state is PeerSync.PairState.Paired) { secrets.remove(device.address); remember(context, state.name) }
        Log.i("kumahon", "Nearby: pairing ${device.name} at ${device.address}: ${state::class.simpleName}")
        state
    }

    fun client(): NearbyClient? = HubHost.store()?.let { NearbyClient(it) { m -> Log.i("kumahon", m) } }

    private suspend fun scan(context: Context, sweep: Boolean): List<Device> {
        val own = HubHost.store()?.hubName.orEmpty()
        val known = paired(context)
        val byName = NsdScan.scan(context, SCAN_MS, SERVICE, own).map { Device(it.name, it.address, it.name in known) }
        if (byName.isNotEmpty() || !sweep) return byName
        val client = client()
        return HubScan.find().map { address ->
            val name = client?.let { c -> known.firstOrNull { c.answers(address, it) } }
            Device(name ?: address, address, name != null)
        }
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
            allowed = { isPaired(app, it) },
        )
    }
}
