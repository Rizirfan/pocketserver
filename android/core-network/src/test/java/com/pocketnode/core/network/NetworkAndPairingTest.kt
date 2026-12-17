package com.pocketnode.core.network

import com.pocketnode.core.network.diagnostics.NetworkInspector
import com.pocketnode.core.network.pairing.QrPairingCodec
import com.pocketnode.core.network.pairing.QrPairingPayload
import org.junit.Assert.*
import org.junit.Test

class NetworkAndPairingTest {

    @Test
    fun tailscaleCgnatRangeDetection() {
        assertTrue(NetworkInspector.isTailscaleCgnat("100.64.0.1"))
        assertTrue(NetworkInspector.isTailscaleCgnat("100.101.42.9"))
        assertTrue(NetworkInspector.isTailscaleCgnat("100.127.255.254"))
        assertFalse(NetworkInspector.isTailscaleCgnat("100.63.0.1"))
        assertFalse(NetworkInspector.isTailscaleCgnat("100.128.0.1"))
        assertFalse(NetworkInspector.isTailscaleCgnat("192.168.1.50"))
    }

    @Test
    fun qrPairingPayloadDoesNotRequireOrExposePassword() {
        val payload = QrPairingPayload(
            serverUrl = "http://100.80.10.2:8443",
            pairingCode = "short_lived_token_abc123",
            expiresAt = "2026-12-17T14:00:00Z",
            username = "alice",
        )
        val encoded = QrPairingCodec.encode(payload)
        assertFalse(encoded.contains("password", ignoreCase = true))

        val decoded = QrPairingCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals("http://100.80.10.2:8443", decoded?.serverUrl)
        assertEquals("short_lived_token_abc123", decoded?.pairingCode)
    }
}
