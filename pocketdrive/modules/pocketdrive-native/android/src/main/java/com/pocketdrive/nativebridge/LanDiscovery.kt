package com.pocketdrive.nativebridge

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import java.net.Inet4Address
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local-network mDNS/NSD discovery for Pock Agent (`_pocketnode._tcp.`).
 */
object LanDiscovery {
  private const val SERVICE_TYPE = "_pocketnode._tcp."
  private const val TXT_SERVER_ID = "server_id"

  fun discoverOnce(
    context: Context,
    timeoutMs: Long = 3500L,
    callback: (Map<String, Any?>?) -> Unit
  ) {
    val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    if (nsd == null) {
      callback(null)
      return
    }

    val done = AtomicBoolean(false)
    val resolving = AtomicBoolean(false)
    val handler = Handler(Looper.getMainLooper())
    var listenerRef: NsdManager.DiscoveryListener? = null

    fun finish(result: Map<String, Any?>?) {
      if (done.compareAndSet(false, true)) {
        handler.removeCallbacksAndMessages(null)
        listenerRef?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        handler.post { callback(result) }
      }
    }

    val discoveryListener = object : NsdManager.DiscoveryListener {
      override fun onDiscoveryStarted(regType: String) {}
      override fun onDiscoveryStopped(serviceType: String) {}
      override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = finish(null)
      override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = finish(null)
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
              val serverId = serviceInfo.attributes[TXT_SERVER_ID]
                ?.toString(Charsets.UTF_8)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

              if (host.isNullOrBlank() || port <= 0) {
                resolving.set(false)
                return
              }

              finish(
                mapOf(
                  "url" to "http://$host:$port",
                  "host" to host,
                  "port" to port,
                  "serverId" to serverId
                )
              )
            }
          }
        )
      }
    }

    listenerRef = discoveryListener
    handler.postDelayed({ finish(null) }, timeoutMs)
    try {
      nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
    } catch (_: Exception) {
      finish(null)
    }
  }
}
