package com.pocketnode.core.network.pairing

import android.graphics.Bitmap
import android.graphics.Color
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

data class QrPairingPayload(
    val v: Int = 1,
    @SerializedName("server_url") val serverUrl: String,
    @SerializedName("pairing_code") val pairingCode: String,
    @SerializedName("expires_at") val expiresAt: String,
    val username: String,
)

object QrPairingCodec {
    private val gson = Gson()

    fun encode(payload: QrPairingPayload): String = gson.toJson(payload)

    /**
     * Accepts, in order:
     * 1. The JSON pairing payload produced by the Agent app (server_url + pairing_code).
     * 2. A plain server URL pasted/scanned by the user, e.g. `http://192.168.1.50:8443`
     *    — decoded with an empty pairing code meaning "connect to this server, then
     *    sign in with username/password" (LAN access without Tailscale).
     * 3. A `pocketnode://pair?url=...&code=...` deep link.
     */
    fun decode(raw: String): QrPairingPayload? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null

        // Plain URL (most common when the user pastes the Agent's connect URL).
        // Take only the first whitespace-delimited token so trailing junk from a
        // sloppy paste does not corrupt the stored server URL.
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            val url = trimmed.split(Regex("\\s")).first().trimEnd('/')
            // A URL may embed a code as ?pair=CODE or #CODE — honour it if present.
            val codeMatch = Regex("(?:pair|code)=([^&\\s#]+)").find(url)
            val hashCode = if (!url.contains('#')) null else url.substringAfter('#').takeIf { it.isNotBlank() }
            return QrPairingPayload(
                serverUrl = url.substringBefore('?').substringBefore('#'),
                pairingCode = codeMatch?.groupValues?.get(1) ?: hashCode ?: "",
                expiresAt = "",
                username = "",
            )
        }

        // pocketnode://pair?url=<encoded>&code=<code>
        if (trimmed.startsWith("pocketnode://")) {
            val query = trimmed.substringAfter("?", "")
            val params = query.split("&").mapNotNull { kv ->
                val parts = kv.split("=", limit = 2)
                if (parts.size == 2) parts[0] to java.net.URLDecoder.decode(parts[1], "UTF-8") else null
            }.toMap()
            val url = params["url"]?.trimEnd('/')
            if (!url.isNullOrBlank()) {
                return QrPairingPayload(
                    serverUrl = url,
                    pairingCode = params["code"] ?: "",
                    expiresAt = params["expires_at"] ?: "",
                    username = params["username"] ?: "",
                )
            }
            return null
        }

        return try {
            val parsed = gson.fromJson(trimmed, QrPairingPayload::class.java)
            if (parsed != null && !parsed.serverUrl.isNullOrBlank()) {
                parsed.copy(
                    pairingCode = parsed.pairingCode ?: "",
                    expiresAt = parsed.expiresAt ?: "",
                    username = parsed.username ?: "",
                )
            } else null
        } catch (_: Exception) {
            null
        }
    }

    /** True when a decoded payload carries a one-time pairing code (vs. plain URL). */
    fun hasPairingCode(payload: QrPairingPayload): Boolean = (payload.pairingCode ?: "").isNotBlank()

    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.RGB_565)
        for (x in 0 until sizePx) {
            for (y in 0 until sizePx) {
                bitmap.setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
            }
        }
        return bitmap
    }
}
