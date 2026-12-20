package com.pocketnode.core.network

import com.pocketnode.core.network.api.ApiErrors
import com.pocketnode.core.network.api.ServerUrls
import com.pocketnode.core.network.diagnostics.NetworkInspector
import java.net.ConnectException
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
        assertTrue(QrPairingCodec.hasPairingCode(decoded!!))
    }

    @Test
    fun plainLanUrlDecodesWithoutPairingCode() {
        // What the user pastes from the Agent app's "connect URL" on the same Wi-Fi.
        val decoded = QrPairingCodec.decode("http://192.168.1.50:8443")
        assertNotNull(decoded)
        assertEquals("http://192.168.1.50:8443", decoded?.serverUrl)
        assertEquals("", decoded?.pairingCode)
        assertFalse(QrPairingCodec.hasPairingCode(decoded!!))
    }

    @Test
    fun plainLanUrlWithTrailingSlashAndPairParam() {
        val decoded = QrPairingCodec.decode("http://192.168.1.50:8443/?pair=abc123")
        assertNotNull(decoded)
        assertEquals("http://192.168.1.50:8443", decoded?.serverUrl?.trimEnd('/'))
        assertEquals("abc123", decoded?.pairingCode)
    }

    @Test
    fun pocketnodeDeepLinkDecodes() {
        val decoded = QrPairingCodec.decode(
            "pocketnode://pair?url=http%3A%2F%2F192.168.1.50%3A8443&code=xyz"
        )
        assertNotNull(decoded)
        assertEquals("http://192.168.1.50:8443", decoded?.serverUrl)
        assertEquals("xyz", decoded?.pairingCode)
    }

    @Test
    fun pairingUrlPrefersLanOverTailscale() {
        val snap = com.pocketnode.core.network.diagnostics.NetworkSnapshot(
            tailscaleIp = "100.64.0.10",
            tailscaleActive = true,
            lanIp = "192.168.1.50",
            activeInterfaces = listOf("wlan0: 192.168.1.50"),
        )
        assertEquals(
            "http://192.168.1.50:8443",
            NetworkInspector.preferredPairingUrl(snap, 8443, "http://127.0.0.1:8443"),
        )
    }

    @Test
    fun serverUrlNormalizationFixesIllConnectedPastes() {
        // Bare LAN IP (no scheme/port) — the classic paste mistake.
        assertEquals("http://192.168.1.50:8443", ServerUrls.normalizeForStorage("192.168.1.50"))
        assertEquals("http://192.168.1.50:8443", ServerUrls.normalizeForStorage("192.168.1.50:8443"))
        // Scheme but no port.
        assertEquals("http://192.168.1.50:8443", ServerUrls.normalizeForStorage("http://192.168.1.50"))
        // Trailing slash / copied API base must not double-append paths.
        assertEquals("http://192.168.1.50:8443", ServerUrls.normalizeForStorage("http://192.168.1.50:8443/"))
        assertEquals("http://192.168.1.50:8443", ServerUrls.normalizeForStorage("http://192.168.1.50:8443/api/v1"))
        // Explicit non-default port is preserved; blank stays blank.
        assertEquals("http://192.168.1.50:9000", ServerUrls.normalizeForStorage("http://192.168.1.50:9000"))
        assertEquals("", ServerUrls.normalizeForStorage("   "))
        // Retrofit form ends with exactly one slash.
        assertEquals("http://192.168.1.50:8443/", ServerUrls.normalize("192.168.1.50"))
    }

    @Test
    fun loopbackDetectionForQrGuard() {
        assertTrue(ServerUrls.isLoopback("http://127.0.0.1:8443"))
        assertTrue(ServerUrls.isLoopback("http://localhost:8443"))
        assertFalse(ServerUrls.isLoopback("http://192.168.1.50:8443"))
    }

    @Test
    fun unreachableServerGivesActionableMessage() {
        val msg = ApiErrors.userMessage(ConnectException("failed"), "http://192.168.1.50:8443")
        assertTrue(msg.contains("192.168.1.50"))
        assertTrue(msg.contains("same Wi-Fi"))
        assertTrue(msg.contains("Started"))
    }

    @Test
    fun pairingUrlFallsBackToTailscaleThenGivenFallback() {
        val tsOnly = com.pocketnode.core.network.diagnostics.NetworkSnapshot(
            tailscaleIp = "100.64.0.10", tailscaleActive = true, lanIp = null, activeInterfaces = emptyList(),
        )
        assertEquals(
            "http://100.64.0.10:8443",
            NetworkInspector.preferredPairingUrl(tsOnly, 8443, "http://127.0.0.1:8443"),
        )
        val none = com.pocketnode.core.network.diagnostics.NetworkSnapshot(
            tailscaleIp = null, tailscaleActive = false, lanIp = null, activeInterfaces = emptyList(),
        )
        assertEquals(
            "http://127.0.0.1:8443",
            NetworkInspector.preferredPairingUrl(none, 8443, "http://127.0.0.1:8443"),
        )
    }
}
