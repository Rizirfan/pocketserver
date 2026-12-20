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
        var lanScore = -1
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
                        } else if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            // LAN-first pairing: prefer a real Wi-Fi/wlan address over
                            // hotspot/ethernet/etc. so the QR works phone-to-phone on
                            // the same Wi-Fi without Tailscale.
                            val score = when {
                                nif.name.startsWith("wlan") -> 100
                                nif.name.contains("wifi", true) -> 90
                                nif.name.startsWith("ap") -> 70 // hotspot
                                nif.name.startsWith("eth") -> 50
                                else -> 10
                            }
                            if (score > lanScore) {
                                lanScore = score
                                lanIp = ip
                            }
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

    /**
     * Best URL for pairing another device: Wi-Fi/LAN first (no Tailscale needed
     * when both phones share a Wi-Fi), then Tailscale, then the given fallback.
     * Never returns a loopback URL for pairing unless nothing else is available.
     */
    fun preferredPairingUrl(snapshot: NetworkSnapshot, port: Int, fallback: String): String {
        snapshot.lanIp?.let { return "http://$it:$port" }
        snapshot.tailscaleIp?.let { return "http://$it:$port" }
        return fallback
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
