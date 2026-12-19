package chimahon.nearby

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kumahub.srs.SyncProtocol
import kumahub.srs.hub.HubServer
import kumahub.srs.hub.HubStore
import java.io.File
import java.util.concurrent.Executors

object NearbyHost {
    const val SERVICE = "_kumahonnearby._tcp."
    private const val PREFS = "kumahon_nearby"
    private const val NAME = "name"

    data class Ask(val device: String, val code: String, val known: Boolean)

    val asking = MutableStateFlow<List<Ask>>(emptyList())
    val broken = MutableStateFlow<Set<String>>(emptySet())
    @Volatile var routes: ((HubServer) -> Unit)? = null
    @Volatile private var server: HubServer? = null
    @Volatile private var hubStore: HubStore? = null
    @Volatile private var transfersStore: NearbyTransfers? = null
    private var registration: NsdManager.RegistrationListener? = null
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "kumahon-nearby").apply { isDaemon = true } }

    fun store(context: Context): HubStore = hubStore ?: synchronized(this) {
        hubStore ?: context.applicationContext.let { app ->
            HubStore(File(app.filesDir, "nearby/nearby.json").also { it.parentFile?.mkdirs() }, name(app), app = SyncProtocol.KUMAHON) { Log.w("kumahon", it) }
        }.also { hubStore = it }
    }

    fun refused(device: String) { broken.update { it + device } }

    fun repaired(device: String) { broken.update { it - device } }

    fun transfers(context: Context): NearbyTransfers = transfersStore ?: synchronized(this) {
        transfersStore ?: NearbyTransfers(File(context.applicationContext.filesDir, "nearby/transfers.json")).also { transfersStore = it }
    }

    fun name(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(NAME, null)?.takeIf { it.isNotBlank() }?.let { return it }
        val name = Settings.Global.getString(context.contentResolver, "device_name")?.takeIf { it.isNotBlank() } ?: Build.MODEL.orEmpty().ifBlank { "kumahon" }
        prefs.edit().putString(NAME, name).apply()
        return name
    }

    fun start(context: Context) {
        val app = context.applicationContext
        worker.execute { runCatching { open(app) }.onFailure { Log.w("kumahon", "Nearby: can't start: $it") } }
    }

    fun stop(context: Context) {
        val app = context.applicationContext
        worker.execute { close(app) }
    }

    fun rename(context: Context) {
        val app = context.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(NAME, name(app) + " " + java.util.UUID.randomUUID().toString().take(3)).apply()
        worker.execute { close(app); hubStore = null; runCatching { open(app) } }
    }

    fun allow(device: String) { server?.allow(device); repaired(device); refresh() }

    fun deny(device: String) { server?.deny(device); refresh() }

    fun refresh() { server?.let { s -> asking.value = s.waiting().map { Ask(it.device, it.code, s.store.secretOf(it.device) != null) } } }

    private fun open(app: Context) {
        if (server != null) return
        val store = store(app)
        val s = HubServer(store, 0, onPairRequest = { _, _ -> refresh() }, log = { Log.i("kumahon", it) })
        routes?.invoke(s)
        s.start()
        server = s
        val reg = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) {}
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) { Log.w("kumahon", "Nearby: nsd $e") }
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
        }
        val info = NsdServiceInfo().apply { serviceName = store.hubName; serviceType = SERVICE; port = s.localPort }
        runCatching { app.getSystemService(NsdManager::class.java).registerService(info, NsdManager.PROTOCOL_DNS_SD, reg); registration = reg }
    }

    private fun close(app: Context) {
        server?.stop(); server = null
        registration?.let { r -> runCatching { app.getSystemService(NsdManager::class.java).unregisterService(r) } }
        registration = null
        asking.value = emptyList()
    }
}
