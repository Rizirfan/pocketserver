package com.pocketnode.core.network.diagnostics

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.net.Inet4Address
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

data class DiscoveredServer(
    val url: String,
    val host: String,
    val port: Int,
    val serverId: String?,
)

/**
 * Local-network (mDNS/NSD) discovery for PocketNode Agent servers.
 * Lets the Client automatically find the Agent again when the server phone's
 * Wi-Fi DHCP IP changes — no manual QR rescan required.
 */
object LanServerDiscovery {
    const val SERVICE_TYPE = "_pocketnode._tcp."
    const val SERVICE_NAME_PREFIX = "PocketNode"
    const val TXT_SERVER_ID = "server_id"

    /**
     * Scans the current LAN for PocketNode servers and returns the first match.
     * If [expectedServerId] is non-blank, only accepts a server with that ID (or
     * returns null if none match within [timeoutMs]).
     */
    suspend fun discover(
        context: Context,
        expectedServerId: String? = null,
        expectedPort: Int? = null,
        timeoutMs: Long = 3_500L,
    ): DiscoveredServer? = withContext(Dispatchers.Main) {
        val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
            ?: return@withContext null
        val targetId = expectedServerId?.trim()?.takeIf { it.isNotEmpty() }

        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val done = AtomicBoolean(false)
                val resolving = AtomicBoolean(false)

                fun finish(result: DiscoveredServer?) {
                    if (done.compareAndSet(false, true)) {
                        if (cont.isActive) cont.resume(result)
                    }
                }

                val discoveryListener = object : NsdManager.DiscoveryListener {
                    val self get() = this
                    override fun onDiscoveryStarted(regType: String) {}
                    override fun onDiscoveryStopped(serviceType: String) {}
                    override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                        runCatching { nsd.stopServiceDiscovery(this) }
                        finish(null)
                    }

                    override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                        finish(null)
                    }

                    override fun onServiceLost(service: NsdServiceInfo) {}

                    override fun onServiceFound(service: NsdServiceInfo) {
                        if (done.get()) return
                        if (!service.serviceType.contains("pocketnode", ignoreCase = true)) return
                        if (!resolving.compareAndSet(false, true)) return

                        @Suppress("DEPRECATION")
                        nsd.resolveService(
                            service,
                            object : NsdManager.ResolveListener {
                                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                                    resolving.set(false)
                                }

                                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                                    @Suppress("DEPRECATION")
                                    val addr = serviceInfo.host
                                    val host = (addr as? Inet4Address)
                                        ?.takeIf { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                                        ?.hostAddress
                                    val port = serviceInfo.port
                                    val txtId = serviceInfo.attributes[TXT_SERVER_ID]
                                        ?.toString(Charsets.UTF_8)
                                        ?.trim()
                                        ?.takeIf { it.isNotEmpty() }

                                    if (host.isNullOrBlank() || port <= 0) {
                                        resolving.set(false)
                                        return
                                    }
                                    if (expectedPort != null && expectedPort > 0 && port != expectedPort) {
                                        resolving.set(false)
                                        return
                                    }
                                    if (targetId != null && txtId != null && txtId != targetId) {
                                        resolving.set(false)
                                        return
                                    }

                                    runCatching { nsd.stopServiceDiscovery(self) }
                                    finish(
                                        DiscoveredServer(
                                            url = "http://$host:$port",
                                            host = host,
                                            port = port,
                                            serverId = txtId,
                                        )
                                    )
                                }
                            },
                        )
                    }
                }

                cont.invokeOnCancellation {
                    runCatching { nsd.stopServiceDiscovery(discoveryListener) }
                }

                try {
                    nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
                } catch (_: Exception) {
                    finish(null)
                }
            }
        }
    }
}
