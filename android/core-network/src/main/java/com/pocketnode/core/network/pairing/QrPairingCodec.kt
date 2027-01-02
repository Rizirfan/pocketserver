package com.pocketnode.core.network.pairing

import android.graphics.Bitmap
import android.graphics.Color
import com.pocketnode.core.network.api.RustBridgeHooks
import java.net.URLDecoder

data class QrPairingPayload(
    val v: Int = 1,
    val serverUrl: String,
    val pairingCode: String,
    val expiresAt: String,
    val username: String,
)

object QrPairingCodec {

    private fun jsonEscape(s: String): String = buildString(s.length + 4) {
        append('"')
        for (c in s) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
        append('"')
    }

    fun encode(payload: QrPairingPayload): String {
        return "{\"v\":${payload.v}," +
            "\"server_url\":${jsonEscape(payload.serverUrl)}," +
            "\"pairing_code\":${jsonEscape(payload.pairingCode)}," +
            "\"expires_at\":${jsonEscape(payload.expiresAt)}," +
            "\"username\":${jsonEscape(payload.username)}}"
    }

    private fun extractJsonString(json: String, key: String): String? {
        val m = Regex(""""${Regex.escape(key)}"\s*:\s*"((?:\\.|[^"\\])*)"""").find(json) ?: return null
        return m.groupValues[1]
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .replace("\\n", "\n")
            .replace("\\r", "\r")
            .replace("\\t", "\t")
    }

    private fun extractJsonInt(json: String, key: String, default: Int): Int {
        val m = Regex(""""${Regex.escape(key)}"\s*:\s*(\d+)""").find(json) ?: return default
        return m.groupValues[1].toIntOrNull() ?: default
    }

    fun decode(raw: String): QrPairingPayload? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null

        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            val url = trimmed.split(Regex("\\s")).first().trimEnd('/')
            val codeMatch = Regex("(?:pair|code)=([^&\\s#]+)").find(url)
            val hashCode = if (!url.contains('#')) null else url.substringAfter('#').takeIf { it.isNotBlank() }
            return QrPairingPayload(
                serverUrl = url.substringBefore('?').substringBefore('#'),
                pairingCode = codeMatch?.groupValues?.get(1) ?: hashCode ?: "",
                expiresAt = "",
                username = "",
            )
        }

        if (trimmed.startsWith("pocketnode://")) {
            val query = trimmed.substringAfter("?", "")
            val params = query.split("&").mapNotNull { kv ->
                val parts = kv.split("=", limit = 2)
                if (parts.size == 2) parts[0] to URLDecoder.decode(parts[1], "UTF-8") else null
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

        if (!trimmed.startsWith("{")) return null
        val serverUrl = extractJsonString(trimmed, "server_url") ?: return null
        if (serverUrl.isBlank()) return null
        return QrPairingPayload(
            v = extractJsonInt(trimmed, "v", 1),
            serverUrl = serverUrl,
            pairingCode = extractJsonString(trimmed, "pairing_code") ?: "",
            expiresAt = extractJsonString(trimmed, "expires_at") ?: "",
            username = extractJsonString(trimmed, "username") ?: "",
        )
    }

    fun hasPairingCode(payload: QrPairingPayload): Boolean = payload.pairingCode.isNotBlank()

    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap {
        val pixels = RustBridgeHooks.qrPixelGenerator?.invoke(content, sizePx)
        if (pixels != null && pixels.size == sizePx * sizePx) {
            return Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
        }
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.RGB_565)
        bmp.eraseColor(Color.WHITE)
        return bmp
    }
}
