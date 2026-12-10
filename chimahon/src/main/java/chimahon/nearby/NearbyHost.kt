package chimahon.nearby

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.provider.Settings
import android.util.Log
import chimahon.srs.Cards
import kotlinx.coroutines.flow.MutableStateFlow
import kumahub.srs.SyncProtocol
import kumahub.srs.hub.HubServer
import kumahub.srs.hub.HubStore
import java.io.File

object NearbyHost {
    const val PORT = 47824
    const val SERVICE = "_kumahonnearby._tcp."
    private const val PREFS = "kumahon_nearby"
    private const val NAME = "name"

    data class Ask(val device: String, val code: String, val known: Boolean)

    val asking = MutableStateFlow<List<Ask>>(emptyList())
    @Volatile var routes: ((HubServer) -> Unit)? = null
    @Volatile private var server: HubServer? = null
    @Volatile private var transfersStore: NearbyTransfers? = null
    private var registration: NsdManager.RegistrationListener? = null

    fun store(): HubStore? = server?.store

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
        Cards.later {
            synchronized(this) {
                if (server != null) return@synchronized
                val store = HubStore(File(app.filesDir, "nearby/nearby.json").also { it.parentFile?.mkdirs() }, name(app), app = SyncProtocol.KUMAHON) { Log.w("kumahon", it) }
                fun listen(port: Int) = HubServer(store, port, onPairRequest = { _, _ -> refresh() }, log = { Log.i("kumahon", it) })
                    .also { routes?.invoke(it); it.start() }
                val running = runCatching { listen(PORT) }.recoverCatching { listen(0) }.getOrElse { Log.w("kumahon", "Nearby: can't listen: $it"); return@synchronized }
                server = running
                register(app, store.hubName, running.localPort)
            }
        }
    }

    fun allow(device: String) { server?.allow(device); refresh() }

    fun rename(context: Context) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(NAME, name(app) + " " + java.util.UUID.randomUUID().toString().take(3)).apply()
        synchronized(this) {
            server?.stop(); server = null
            registration?.let { r -> runCatching { app.getSystemService(NsdManager::class.java).unregisterService(r) } }
            registration = null
        }
        start(app)
    }

    fun deny(device: String) { server?.deny(device); refresh() }

    fun refresh() { server?.let { s -> asking.value = s.waiting().map { Ask(it.device, it.code, s.store.secretOf(it.device) != null) } } }

    private fun register(app: Context, name: String, port: Int) {
        val reg = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) {}
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) { Log.w("kumahon", "Nearby: nsd $e") }
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
        }
        val info = NsdServiceInfo().apply { serviceName = name; serviceType = SERVICE; this.port = port }
        runCatching { app.getSystemService(NsdManager::class.java).registerService(info, NsdManager.PROTOCOL_DNS_SD, reg); registration = reg }
    }
}
