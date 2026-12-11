package chimahon.nearby

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.resume

internal object NsdScan {
    class Found(val name: String, val address: String)

    private val resolving = Mutex()
    private const val RESOLVE_MS = 2_000L
    private const val RETRY_MS = 300L
    private const val PARALLEL_FROM = 34

    suspend fun scan(context: Context, ms: Long, type: String, skip: String): List<Found> {
        val nsd = context.getSystemService(NsdManager::class.java) ?: return emptyList()
        val out = CopyOnWriteArrayList<Found>()
        return coroutineScope {
            val listener = object : NsdManager.DiscoveryListener {
                override fun onServiceFound(info: NsdServiceInfo) {
                    if (info.serviceName == skip) return
                    launch {
                        val i = resolve(nsd, info) ?: return@launch
                        val host = hostOf(i) ?: return@launch
                        out.removeAll { it.name == i.serviceName }
                        out += Found(i.serviceName, "$host:${i.port}")
                    }
                }
                override fun onServiceLost(info: NsdServiceInfo) {}
                override fun onDiscoveryStarted(type: String) {}
                override fun onDiscoveryStopped(type: String) {}
                override fun onStartDiscoveryFailed(type: String, e: Int) { Log.w("kumahon", "Nearby: discovery $e") }
                override fun onStopDiscoveryFailed(type: String, e: Int) {}
            }
            runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener) }.onFailure { return@coroutineScope emptyList() }
            try { delay(ms) } finally { runCatching { nsd.stopServiceDiscovery(listener) } }
            coroutineContext.cancelChildren()
            out.toList()
        }
    }

    private fun hostOf(i: NsdServiceInfo): String? {
        @Suppress("DEPRECATION")
        val any = (if (Build.VERSION.SDK_INT >= 34) i.hostAddresses.firstOrNull { it is Inet4Address } else null) ?: i.host ?: return null
        val text = any.hostAddress ?: return null
        return if (any is Inet4Address) text else "[" + text.replace("%", "%25") + "]"
    }

    private suspend fun resolve(nsd: NsdManager, info: NsdServiceInfo): NsdServiceInfo? =
        if (Build.VERSION.SDK_INT < PARALLEL_FROM) resolving.withLock { resolveRetrying(nsd, info) } else resolveRetrying(nsd, info)

    private suspend fun resolveRetrying(nsd: NsdManager, info: NsdServiceInfo): NsdServiceInfo? {
        var r = once(nsd, info)
        if (r.second == NsdManager.FAILURE_ALREADY_ACTIVE) {
            delay(RETRY_MS)
            r = once(nsd, info)
        }
        return r.first
    }

    private suspend fun once(nsd: NsdManager, info: NsdServiceInfo): Pair<NsdServiceInfo?, Int> = withTimeoutOrNull(RESOLVE_MS) {
        suspendCancellableCoroutine { c ->
            @Suppress("DEPRECATION")
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onServiceResolved(i: NsdServiceInfo) { if (c.isActive) c.resume(i to 0) }
                override fun onResolveFailed(i: NsdServiceInfo, e: Int) {
                    Log.w("kumahon", "Nearby: resolve ${i.serviceName}: $e")
                    if (c.isActive) c.resume(null to e)
                }
            })
        }
    } ?: (null to -1)
}
