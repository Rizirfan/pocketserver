package com.pocketnode.core.network.diagnostics

import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

data class NetworkSnapshot(
    val tailscaleIp: String?,
    val tailscaleActive: Boolean,
    val lanIp: String?,
    val activeInterfaces: List<String>,
)

object NetworkInspector {

    fun inspect(): NetworkSnapshot {
        var tailscaleIp: String? = null
        var tailscaleTunUp = false
        var lanIp: String? = null
        val activeIfaces = mutableListOf<String>()

        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue

                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        activeIfaces.add("${nif.name}: $ip")
                        if (isTailscaleCgnat(ip)) {
                            tailscaleIp = ip
                            tailscaleTunUp = true
                        } else if (nif.name.startsWith("tun") && tailscaleIp == null) {
                            tailscaleTunUp = true
                        } else if (lanIp == null && (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172."))) {
                            lanIp = ip
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }

        return NetworkSnapshot(
            tailscaleIp = tailscaleIp,
            tailscaleActive = tailscaleTunUp || tailscaleIp != null,
            lanIp = lanIp,
            activeInterfaces = activeIfaces,
        )
    }

    /** Tailscale assigns CGNAT addresses in 100.64.0.0/10 (100.64.x.x - 100.127.x.x). */
    fun isTailscaleCgnat(ip: String): Boolean {
        val parts = ip.split(".")
        if (parts.size != 4) return false
        val first = parts[0].toIntOrNull() ?: return false
        val second = parts[1].toIntOrNull() ?: return false
        return first == 100 && second in 64..127
    }

    fun tcpReachable(host: String, port: Int, timeoutMs: Int = 2500): Pair<Boolean, Long> {
        val start = System.currentTimeMillis()
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
            }
            true to (System.currentTimeMillis() - start)
        } catch (_: Exception) {
            false to (System.currentTimeMillis() - start)
        }
    }
}
